package com.spherestudio.pano360.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.camera.view.PreviewView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewModelScope
import com.spherestudio.pano360.capture.CameraCaptureManager
import com.spherestudio.pano360.capture.CameraFov
import com.spherestudio.pano360.capture.CapturedFrameMetadata
import com.spherestudio.pano360.capture.SessionManifest
import com.spherestudio.pano360.capture.SessionStorage
import com.spherestudio.pano360.metadata.GpanoXmpWriter
import com.spherestudio.pano360.planner.CaptureSessionState
import com.spherestudio.pano360.planner.SessionStatus
import com.spherestudio.pano360.planner.SphereTargetPlanner
import com.spherestudio.pano360.sensors.OrientationSample
import com.spherestudio.pano360.sensors.OrientationTracker
import com.spherestudio.pano360.stitching.EquirectangularStitcher
import com.spherestudio.pano360.stitching.StitchConfig
import com.spherestudio.pano360.stitching.StitchState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class AppDestination {
    CAPTURE,
    STITCH,
    VIEWER
}

class PanoViewModel(application: Application) : AndroidViewModel(application) {

    private val sessionStorage = SessionStorage(application)
    private val orientationTracker = OrientationTracker(application)
    private val cameraManager = CameraCaptureManager(application, sessionStorage)
    private val stitcher = EquirectangularStitcher(sessionStorage)

    private var planner = SphereTargetPlanner()
    private var captureInProgress = false
    private var stitchJob: Job? = null
    private var dwellAccumulatedMs = 0L
    private var lastDwellTickMs = 0L
    private var lastDwellTargetId: String? = null

    val orientation: StateFlow<OrientationSample> = orientationTracker.orientation

    private val _destination = MutableStateFlow(AppDestination.CAPTURE)
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _sessionState = MutableStateFlow(createInitialSessionState())
    val sessionState: StateFlow<CaptureSessionState> = _sessionState.asStateFlow()

    private val _capturedFrames = MutableStateFlow<List<CapturedFrameMetadata>>(emptyList())
    val capturedFrames: StateFlow<List<CapturedFrameMetadata>> = _capturedFrames.asStateFlow()

    private val _dwellProgress = MutableStateFlow(0f)
    val dwellProgress: StateFlow<Float> = _dwellProgress.asStateFlow()

    private val _stitchState = MutableStateFlow<StitchState>(StitchState.Idle)
    val stitchState: StateFlow<StitchState> = _stitchState.asStateFlow()

    private val _viewerBitmap = MutableStateFlow<Bitmap?>(null)
    val viewerBitmap: StateFlow<Bitmap?> = _viewerBitmap.asStateFlow()

    private val _xmpPreview = MutableStateFlow("")
    val xmpPreview: StateFlow<String> = _xmpPreview.asStateFlow()

    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    init {
        orientationTracker.start()
        startAutoCaptureLoop()
    }

    private fun createInitialSessionState(): CaptureSessionState {
        val id = "pano_${UUID.randomUUID().toString().take(8)}"
        val targets = planner.generateTargets()
        return CaptureSessionState(
            sessionId = id,
            status = SessionStatus.IDLE,
            targets = targets
        )
    }

    fun updateDisplayRotation(rotation: Int) {
        orientationTracker.displayRotation = rotation
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner, previewView: PreviewView) {
        cameraManager.bindCamera(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            onReady = { fov: CameraFov ->
                if (_sessionState.value.status == SessionStatus.IDLE && _capturedFrames.value.isEmpty()) {
                    planner = SphereTargetPlanner(
                        horizontalFovDeg = fov.horizontalDeg,
                        verticalFovDeg = fov.verticalDeg
                    )
                    _sessionState.update { it.copy(targets = planner.generateTargets()) }
                }
            },
            onError = { err ->
                _errorBanner.value = "Camera initialization failed: ${err.message}"
            }
        )
    }

    fun startOrResumeSession() {
        val locked = cameraManager.setExposureAndWhiteBalanceLock(true)
        _sessionState.update {
            it.copy(
                status = SessionStatus.CAPTURING,
                exposureLocked = locked,
                whiteBalanceLocked = locked
            )
        }
        _errorBanner.value = null
    }

    fun pauseSession() {
        dwellAccumulatedMs = 0L
        _dwellProgress.value = 0f
        _sessionState.update { it.copy(status = SessionStatus.PAUSED) }
    }

    fun resetSession() {
        stitchJob?.cancel()
        val oldId = _sessionState.value.sessionId
        viewModelScope.launch { sessionStorage.deleteSession(oldId) }
        cameraManager.setExposureAndWhiteBalanceLock(false)
        dwellAccumulatedMs = 0L
        _dwellProgress.value = 0f
        _capturedFrames.value = emptyList()
        _stitchState.value = StitchState.Idle
        _viewerBitmap.value = null
        _sessionState.value = createInitialSessionState()
    }

    fun navigateTo(dest: AppDestination) {
        _destination.value = dest
    }

    private fun startAutoCaptureLoop() {
        viewModelScope.launch {
            while (true) {
                delay(50L)
                val state = _sessionState.value
                if (state.status != SessionStatus.CAPTURING || captureInProgress) {
                    dwellAccumulatedMs = 0L
                    _dwellProgress.value = 0f
                    lastDwellTickMs = System.currentTimeMillis()
                    continue
                }

                val pose = orientation.value
                val nearest = planner.findNearestUncapturedTarget(
                    targets = state.targets,
                    currentYawDeg = pose.yawDeg,
                    currentPitchDeg = pose.pitchDeg
                )

                if (nearest == null) {
                    _sessionState.update { it.copy(status = SessionStatus.COMPLETED, activeTargetId = null) }
                    _dwellProgress.value = 0f
                    continue
                }

                val (target, distDeg) = nearest
                _sessionState.update { it.copy(activeTargetId = target.id) }

                val now = System.currentTimeMillis()
                val dt = (now - lastDwellTickMs).coerceIn(0L, 200L)
                lastDwellTickMs = now

                val aligned = distDeg <= 6.5f && pose.isSteady
                if (aligned && lastDwellTargetId == target.id) {
                    dwellAccumulatedMs += dt
                    val frac = (dwellAccumulatedMs / 480f).coerceIn(0f, 1f)
                    _dwellProgress.value = frac
                    if (dwellAccumulatedMs >= 480L) {
                        dwellAccumulatedMs = 0L
                        _dwellProgress.value = 0f
                        triggerFrameCapture(target.id, pose)
                    }
                } else {
                    lastDwellTargetId = target.id
                    dwellAccumulatedMs = 0L
                    _dwellProgress.value = 0f
                }
            }
        }
    }

    fun captureNearestManually() {
        val state = _sessionState.value
        val pose = orientation.value
        val nearest = planner.findNearestUncapturedTarget(state.targets, pose.yawDeg, pose.pitchDeg) ?: return
        triggerFrameCapture(nearest.first.id, pose)
    }

    private fun triggerFrameCapture(targetId: String, pose: OrientationSample) {
        if (captureInProgress) return
        captureInProgress = true
        val state = _sessionState.value

        viewModelScope.launch {
            try {
                val frameMeta = cameraManager.captureFrame(
                    sessionId = state.sessionId,
                    targetId = targetId,
                    pose = pose,
                    aeLocked = state.exposureLocked,
                    awbLocked = state.whiteBalanceLocked
                )
                val updatedFrames = _capturedFrames.value + frameMeta
                _capturedFrames.value = updatedFrames

                val updatedTargets = state.targets.map {
                    if (it.id == targetId) it.copy(isCaptured = true, capturedFilePath = frameMeta.fileName) else it
                }
                val allDone = updatedTargets.all { it.isCaptured }
                _sessionState.update {
                    it.copy(
                        targets = updatedTargets,
                        status = if (allDone) SessionStatus.COMPLETED else it.status
                    )
                }

                sessionStorage.saveManifest(
                    SessionManifest(
                        sessionId = state.sessionId,
                        createdAtMs = updatedFrames.first().timestampMs,
                        frames = updatedFrames
                    )
                )
            } catch (t: Throwable) {
                _errorBanner.value = "Capture error: ${t.message}"
            } finally {
                captureInProgress = false
            }
        }
    }

    fun startStitching(outputWidthPx: Int = 4096) {
        stitchJob?.cancel()
        val session = _sessionState.value
        val frames = _capturedFrames.value

        _destination.value = AppDestination.STITCH
        stitchJob = viewModelScope.launch {
            _stitchState.value = StitchState.Running(0.01f, "Preparing equirectangular stitch...")
            val result = stitcher.stitchSession(
                sessionId = session.sessionId,
                frames = frames,
                config = StitchConfig(outputWidthPx = outputWidthPx, outputHeightPx = outputWidthPx / 2)
            ) { progress, stage ->
                _stitchState.value = StitchState.Running(progress, stage)
            }
            _stitchState.value = result

            if (result is StitchState.Success) {
                _xmpPreview.value = GpanoXmpWriter.buildGpanoXmpXml(
                    widthPx = result.widthPx,
                    heightPx = result.heightPx,
                    initialHeadingDeg = frames.firstOrNull()?.yawDeg ?: 0f
                )
                loadViewerBitmap(result.outputFile)
            }
        }
    }

    fun cancelStitching() {
        stitchJob?.cancel()
        _stitchState.value = StitchState.Cancelled
    }

    private fun loadViewerBitmap(file: File) {
        val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
        _viewerBitmap.value = BitmapFactory.decodeFile(file.absolutePath, opts)
    }

    override fun onCleared() {
        orientationTracker.stop()
        cameraManager.release()
        super.onCleared()
    }
}
