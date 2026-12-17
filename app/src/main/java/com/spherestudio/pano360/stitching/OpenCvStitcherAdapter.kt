package com.spherestudio.pano360.stitching

import com.spherestudio.pano360.capture.CapturedFrameMetadata
import java.io.File

/**
 * Optional adapter interface for OpenCV Android SDK (`org.opencv:opencv:4.10.0`).
 *
 * When enabled:
 * 1. Initialize native libs via `OpenCVLoader.initLocal()` in Application.onCreate().
 * 2. Load frames as `Mat` via `Imgcodecs.imread(...)`.
 * 3. Run `Stitcher.create(Stitcher.PANORAMA)` (or custom `ORB` + `BundleAdjusterRay`
 *    seeded with IMU yaw/pitch/roll + `SphericalWarper` + `MultiBandBlender`).
 * 4. Write the 2:1 equirectangular output and pass it to `GpanoXmpWriter`.
 */
object OpenCvStitcherAdapter {

    fun isOpenCvBundled(): Boolean {
        return runCatching {
            Class.forName("org.opencv.stitching.Stitcher")
            true
        }.getOrDefault(false)
    }

    fun describeCapability(): String =
        if (isOpenCvBundled()) {
            "OpenCV Android SDK detected: feature-based bundle adjustment & multi-band blending available."
        } else {
            "Using zero-dependency pure-Kotlin IMU inverse-spherical stitcher (OpenCV AAR not bundled)."
        }

    @Suppress("UNUSED_PARAMETER")
    fun stitchWithOpenCvPlaceholder(
        frameFiles: List<File>,
        poses: List<CapturedFrameMetadata>,
        outputFile: File
    ): StitchState {
        if (!isOpenCvBundled()) {
            return StitchState.Error(
                message = "OpenCV SDK is not enabled in build.gradle.kts. Falling back to built-in EquirectangularStitcher.",
                recoverable = true
            )
        }
        return StitchState.Error(
            message = "Wire org.opencv.stitching.Stitcher.stitch(mats, pano) after uncommenting the OpenCV dependency.",
            recoverable = true
        )
    }
}
