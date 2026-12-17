package com.spherestudio.pano360.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.spherestudio.pano360.planner.SessionStatus
import com.spherestudio.pano360.planner.SphereTargetPlanner

@Composable
fun CaptureScreen(
    viewModel: PanoViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val session by viewModel.sessionState.collectAsState()
    val orientation by viewModel.orientation.collectAsState()
    val dwellProgress by viewModel.dwellProgress.collectAsState()
    val errorBanner by viewModel.errorBanner.collectAsState()

    if (!hasCameraPermission) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(StudioBackground)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Camera Permission Required",
                color = StudioTextPrimary,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "SphereForge 360 needs rear camera access alongside gyroscope sensors to capture aligned spherical frames.",
                color = StudioTextSecondary,
                fontSize = 14.sp
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                Text("Grant Camera Access")
            }
        }
        return
    }

    Box(modifier = modifier.fillMaxSize().background(StudioBackground)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.PERFORMANCE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    viewModel.bindCamera(lifecycleOwner, this)
                }
            }
        )

        // Spherical reticle & target dot overlay projected into view space
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val pxPerDeg = size.width / 64f

            // Horizon reference line
            val horizonY = cy + orientation.pitchDeg * pxPerDeg
            drawLine(
                color = Color.White.copy(alpha = 0.22f),
                start = Offset(0f, horizonY),
                end = Offset(size.width, horizonY),
                strokeWidth = 1.5f
            )

            // Project planned spherical targets relative to current camera orientation
            for (target in session.targets) {
                val dYaw = SphereTargetPlanner.shortestSignedYawDeltaDeg(orientation.yawDeg, target.yawDeg)
                val dPitch = target.pitchDeg - orientation.pitchDeg
                val tx = cx + dYaw * pxPerDeg
                val ty = cy - dPitch * pxPerDeg

                if (tx in -60f..(size.width + 60f) && ty in -60f..(size.height + 60f)) {
                    val isActive = target.id == session.activeTargetId
                    val dotColor = when {
                        target.isCaptured -> StudioEmerald
                        isActive -> StudioAmber
                        else -> Color.White.copy(alpha = 0.72f)
                    }
                    drawCircle(
                        color = dotColor,
                        radius = if (isActive) 15f else 10f,
                        center = Offset(tx, ty)
                    )
                    if (!target.isCaptured) {
                        drawCircle(
                            color = dotColor.copy(alpha = 0.45f),
                            radius = if (isActive) 28f else 18f,
                            center = Offset(tx, ty),
                            style = Stroke(width = 2.5f)
                        )
                    }
                }
            }

            // Center viewfinder reticle + steadiness dwell arc
            val reticleColor = if (orientation.isSteady) StudioAmber else Color.White.copy(alpha = 0.85f)
            drawCircle(
                color = reticleColor,
                radius = 44f,
                center = Offset(cx, cy),
                style = Stroke(width = 2.5f)
            )
            if (dwellProgress > 0f) {
                drawArc(
                    color = StudioEmerald,
                    startAngle = -90f,
                    sweepAngle = 360f * dwellProgress,
                    useCenter = false,
                    topLeft = Offset(cx - 52f, cy - 52f),
                    size = androidx.compose.ui.geometry.Size(104f, 104f),
                    style = Stroke(width = 6f, cap = StrokeCap.Round)
                )
            }
        }

        // Top HUD bar: progress, sensor yaw/pitch/roll, AE/AWB lock state
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.58f))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${session.capturedCount}/${session.totalTargets} frames (${session.completionPercent}%)",
                    color = StudioTextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (session.exposureLocked) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "AE/AWB Locked",
                            tint = StudioAmber,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = if (session.exposureLocked) "AE/AWB Locked" else "Auto Exposure",
                        color = if (session.exposureLocked) StudioAmber else StudioTextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { session.completionFraction },
                modifier = Modifier.fillMaxWidth().height(4.dp),
                color = StudioAmber,
                trackColor = StudioBorder
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Yaw %.1f° · Pitch %.1f° · Vel %.1f°/s · %s".format(
                    orientation.yawDeg,
                    orientation.pitchDeg,
                    orientation.angularVelocityDegPerSec,
                    orientation.sensorSource
                ),
                color = StudioTextSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
            errorBanner?.let { msg ->
                Spacer(Modifier.height(4.dp))
                Text(text = msg, color = StudioError, fontSize = 12.sp)
            }
        }

        // Bottom control bar: Start/Pause, Manual Capture, Reset, Stitch
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = { viewModel.resetSession() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Reset", modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text("Reset")
            }

            Button(
                onClick = {
                    when (session.status) {
                        SessionStatus.CAPTURING -> viewModel.pauseSession()
                        else -> viewModel.startOrResumeSession()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = StudioAmber),
                shape = CircleShape,
                modifier = Modifier.size(62.dp)
            ) {
                Icon(
                    imageVector = if (session.status == SessionStatus.CAPTURING) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (session.status == SessionStatus.CAPTURING) "Pause Capture" else "Start Capture",
                    tint = Color(0xFF111317),
                    modifier = Modifier.size(28.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.captureNearestManually() },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Manual Capture", modifier = Modifier.size(18.dp))
                }
                Button(
                    onClick = { viewModel.startStitching() },
                    enabled = session.capturedCount >= 3
                ) {
                    Text("Stitch")
                }
            }
        }
    }
}
