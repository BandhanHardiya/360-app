package com.spherestudio.pano360.stitching

import java.io.File

sealed interface StitchState {
    data object Idle : StitchState
    data class Running(val progress: Float, val stage: String) : StitchState
    data class Success(val outputFile: File, val widthPx: Int, val heightPx: Int, val framesUsed: Int) : StitchState
    data class Error(val message: String, val recoverable: Boolean = true) : StitchState
    data object Cancelled : StitchState
}

data class StitchConfig(
    val outputWidthPx: Int = 4096,
    val outputHeightPx: Int = 2048,
    val minRequiredFrames: Int = 3,
    val featherPower: Float = 2.0f
) {
    init {
        require(outputWidthPx == outputHeightPx * 2) {
            "Equirectangular panorama must maintain a strict 2:1 aspect ratio"
        }
    }
}
