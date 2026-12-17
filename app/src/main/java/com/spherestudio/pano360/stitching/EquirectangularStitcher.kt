package com.spherestudio.pano360.stitching

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.spherestudio.pano360.capture.CapturedFrameMetadata
import com.spherestudio.pano360.capture.SessionStorage
import com.spherestudio.pano360.metadata.GpanoXmpWriter
import com.spherestudio.pano360.sensors.OrientationTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure-Kotlin / Android inverse-spherical equirectangular stitcher with raised-cosine
 * seam feathering. Projects each output (lon, lat) ray into each frame's camera frustum
 * using its recorded IMU rotation matrix and blends overlapping views smoothly.
 */
class EquirectangularStitcher(
    private val sessionStorage: SessionStorage
) {

    private data class LoadedFrame(
        val meta: CapturedFrameMetadata,
        val pixels: IntArray,
        val width: Int,
        val height: Int,
        val invRotMatrix: FloatArray,
        val fx: Float,
        val fy: Float,
        val cx: Float,
        val cy: Float
    )

    suspend fun stitchSession(
        sessionId: String,
        frames: List<CapturedFrameMetadata>,
        config: StitchConfig = StitchConfig(),
        onProgress: (Float, String) -> Unit
    ): StitchState = withContext(Dispatchers.Default) {
        if (frames.size < config.minRequiredFrames) {
            return@withContext StitchState.Error(
                message = "At least ${config.minRequiredFrames} captured frames are required to stitch a panorama (found ${frames.size})."
            )
        }

        val framesDir = sessionStorage.getFramesDir(sessionId)
        val loadedFrames = mutableListOf<LoadedFrame>()

        try {
            onProgress(0.04f, "Decoding ${frames.size} captured frames...")
            for ((index, meta) in frames.withIndex()) {
                coroutineContext.ensureActive()
                val file = File(framesDir, meta.fileName)
                if (!file.exists()) continue

                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                val bmp = BitmapFactory.decodeFile(file.absolutePath, opts)
                    ?: continue

                val w = bmp.width
                val h = bmp.height
                val pixels = IntArray(w * h)
                bmp.getPixels(pixels, 0, w, 0, 0, w, h)
                bmp.recycle()

                val camToWorld = OrientationTracker.buildCameraToWorldMatrix(
                    meta.yawDeg, meta.pitchDeg, meta.rollDeg
                )
                // Transpose = inverse for orthonormal rotation matrix (worldToCamera)
                val worldToCam = floatArrayOf(
                    camToWorld[0], camToWorld[3], camToWorld[6],
                    camToWorld[1], camToWorld[4], camToWorld[7],
                    camToWorld[2], camToWorld[5], camToWorld[8]
                )

                val hfovRad = meta.horizontalFovDeg * (PI.toFloat() / 180f)
                val vfovRad = meta.verticalFovDeg * (PI.toFloat() / 180f)
                val fx = (w * 0.5f) / tan(hfovRad * 0.5f)
                val fy = (h * 0.5f) / tan(vfovRad * 0.5f)

                loadedFrames += LoadedFrame(
                    meta = meta,
                    pixels = pixels,
                    width = w,
                    height = h,
                    invRotMatrix = worldToCam,
                    fx = fx,
                    fy = fy,
                    cx = w * 0.5f,
                    cy = h * 0.5f
                )
                onProgress(0.04f + 0.16f * ((index + 1f) / frames.size), "Loaded frame ${index + 1}/${frames.size}")
            }

            if (loadedFrames.size < config.minRequiredFrames) {
                return@withContext StitchState.Error(
                    message = "Readable frame count (${loadedFrames.size}) is below minimum (${config.minRequiredFrames})."
                )
            }

            val outW = config.outputWidthPx
            val outH = config.outputHeightPx
            val outPixels = IntArray(outW * outH)

            onProgress(0.22f, "Warping and feather-blending 2:1 equirectangular sphere...")

            val rowBatch = 32
            for (yStart in 0 until outH step rowBatch) {
                coroutineContext.ensureActive()
                val yEnd = min(outH, yStart + rowBatch)

                for (y in yStart until yEnd) {
                    val v = (y + 0.5f) / outH.toFloat()
                    // lat in [+PI/2 .. -PI/2]
                    val lat = (0.5f - v) * PI.toFloat()
                    val cosLat = cos(lat)
                    val sinLat = sin(lat)

                    for (x in 0 until outW) {
                        val u = (x + 0.5f) / outW.toFloat()
                        // lon in [-PI .. +PI]
                        val lon = (u - 0.5f) * (2f * PI.toFloat())
                        val wx = cosLat * sin(lon)
                        val wy = sinLat
                        val wz = cosLat * cos(lon)

                        var rSum = 0f
                        var gSum = 0f
                        var bSum = 0f
                        var wSum = 0f

                        for (frame in loadedFrames) {
                            val m = frame.invRotMatrix
                            val cz = m[6] * wx + m[7] * wy + m[8] * wz
                            if (cz <= 0.05f) continue

                            val cxCam = m[0] * wx + m[1] * wy + m[2] * wz
                            val cyCam = m[3] * wx + m[4] * wy + m[5] * wz

                            val px = frame.cx + (cxCam / cz) * frame.fx
                            val py = frame.cy - (cyCam / cz) * frame.fy

                            if (px < 0f || px >= frame.width - 1f || py < 0f || py >= frame.height - 1f) {
                                continue
                            }

                            // Normalized border distance weight for raised-cosine seam feathering
                            val nx = abs((px / frame.width) * 2f - 1f)
                            val ny = abs((py / frame.height) * 2f - 1f)
                            val edgeDist = max(0f, 1f - max(nx, ny))
                            val weight = edgeDist.pow(config.featherPower).coerceAtLeast(1e-4f)

                            val x0 = floor(px).toInt()
                            val y0 = floor(py).toInt()
                            val dx = px - x0
                            val dy = py - y0
                            val rowStride = frame.width

                            val c00 = frame.pixels[y0 * rowStride + x0]
                            val c10 = frame.pixels[y0 * rowStride + x0 + 1]
                            val c01 = frame.pixels[(y0 + 1) * rowStride + x0]
                            val c11 = frame.pixels[(y0 + 1) * rowStride + x0 + 1]

                            val w00 = (1f - dx) * (1f - dy)
                            val w10 = dx * (1f - dy)
                            val w01 = (1f - dx) * dy
                            val w11 = dx * dy

                            val r = Color.red(c00) * w00 + Color.red(c10) * w10 + Color.red(c01) * w01 + Color.red(c11) * w11
                            val g = Color.green(c00) * w00 + Color.green(c10) * w10 + Color.green(c01) * w01 + Color.green(c11) * w11
                            val b = Color.blue(c00) * w00 + Color.blue(c10) * w10 + Color.blue(c01) * w01 + Color.blue(c11) * w11

                            rSum += r * weight
                            gSum += g * weight
                            bSum += b * weight
                            wSum += weight
                        }

                        outPixels[y * outW + x] = if (wSum > 0f) {
                            Color.rgb(
                                (rSum / wSum).toInt().coerceIn(0, 255),
                                (gSum / wSum).toInt().coerceIn(0, 255),
                                (bSum / wSum).toInt().coerceIn(0, 255)
                            )
                        } else {
                            // Soft horizon-matched fill for uncaptured zenith/nadir cap regions
                            val shade = if (wy > 0f) 22 else 16
                            Color.rgb(shade, shade + 3, shade + 8)
                        }
                    }
                }

                val frac = yEnd.toFloat() / outH.toFloat()
                onProgress(0.22f + frac * 0.66f, "Blending equirectangular projection (${(frac * 100).toInt()}%)")
            }

            coroutineContext.ensureActive()
            onProgress(0.90f, "Encoding panorama JPEG and writing GPano XMP metadata...")

            val outBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            outBitmap.setPixels(outPixels, 0, outW, 0, 0, outW, outH)

            val outputFile = sessionStorage.getOutputPanoramaFile(sessionId)
            withContext(Dispatchers.IO) {
                FileOutputStream(outputFile).use { stream ->
                    outBitmap.compress(Bitmap.CompressFormat.JPEG, 94, stream)
                }
            }
            outBitmap.recycle()

            GpanoXmpWriter.writeGpanoMetadata(
                jpegFile = outputFile,
                widthPx = outW,
                heightPx = outH,
                initialHeadingDeg = frames.first().yawDeg
            )

            onProgress(1f, "Panorama ready")
            StitchState.Success(
                outputFile = outputFile,
                widthPx = outW,
                heightPx = outH,
                framesUsed = loadedFrames.size
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            StitchState.Error(
                message = "Device memory exhausted during stitching. Try exporting at 2048×1024 resolution.",
                recoverable = true
            )
        } catch (t: Throwable) {
            StitchState.Error(
                message = t.message ?: "Unexpected stitching failure",
                recoverable = true
            )
        }
    }
}
