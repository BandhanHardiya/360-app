package com.spherestudio.pano360.viewer

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import android.view.ScaleGestureDetector

/**
 * Interactive 360-degree OpenGL ES surface view supporting touch drag look-around,
 * pinch-to-zoom FOV control, and live gyroscope orientation injection.
 */
@SuppressLint("ViewConstructor")
class SphereViewerGlSurfaceView(context: Context) : GLSurfaceView(context) {

    private val sphereRenderer = SphereRenderer()
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    var gyroEnabled: Boolean = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                sphereRenderer.fovDeg = (sphereRenderer.fovDeg / detector.scaleFactor).coerceIn(35f, 100f)
                requestRender()
                return true
            }
        }
    )

    init {
        setEGLContextClientVersion(2)
        setRenderer(sphereRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun loadPanorama(bitmap: Bitmap) {
        queueEvent {
            sphereRenderer.setPanoramaBitmap(bitmap)
            requestRender()
        }
    }

    fun updateGyroOrientation(yawDeg: Float, pitchDeg: Float) {
        if (!gyroEnabled) return
        sphereRenderer.yawDeg = yawDeg
        sphereRenderer.pitchDeg = pitchDeg.coerceIn(-85f, 85f)
        requestRender()
    }

    fun resetCamera() {
        sphereRenderer.yawDeg = 0f
        sphereRenderer.pitchDeg = 0f
        sphereRenderer.fovDeg = 75f
        requestRender()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress) return true

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!gyroEnabled) {
                    val dx = event.x - lastTouchX
                    val dy = event.y - lastTouchY
                    val sensitivity = sphereRenderer.fovDeg / 900f
                    sphereRenderer.yawDeg -= dx * sensitivity
                    sphereRenderer.pitchDeg = (sphereRenderer.pitchDeg + dy * sensitivity).coerceIn(-85f, 85f)
                    requestRender()
                }
                lastTouchX = event.x
                lastTouchY = event.y
            }
        }
        return true
    }
}
