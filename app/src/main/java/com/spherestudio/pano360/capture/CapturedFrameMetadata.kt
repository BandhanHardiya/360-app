package com.spherestudio.pano360.capture

import kotlinx.serialization.Serializable

@Serializable
data class CapturedFrameMetadata(
    val frameId: String,
    val targetId: String,
    val fileName: String,
    val yawDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val horizontalFovDeg: Float,
    val verticalFovDeg: Float,
    val widthPx: Int,
    val heightPx: Int,
    val timestampMs: Long,
    val aeLocked: Boolean,
    val awbLocked: Boolean
)

@Serializable
data class SessionManifest(
    val sessionId: String,
    val createdAtMs: Long,
    val frames: List<CapturedFrameMetadata> = emptyList(),
    val stitchedPanoramaFile: String? = null
)
