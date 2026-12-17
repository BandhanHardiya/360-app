package com.spherestudio.pano360.stitching

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.spherestudio.pano360.capture.SessionStorage

/**
 * Background WorkManager worker so long equirectangular stitches survive configuration
 * changes and report progress back to Jetpack Compose via WorkInfo.
 */
class StitchingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val sessionId = inputData.getString(KEY_SESSION_ID)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing sessionId"))

        val storage = SessionStorage(applicationContext)
        val manifest = storage.loadManifest(sessionId)
            ?: return Result.failure(workDataOf(KEY_ERROR to "Session manifest not found"))

        val outWidth = inputData.getInt(KEY_OUTPUT_WIDTH, 4096)
        val outHeight = outWidth / 2
        val stitcher = EquirectangularStitcher(storage)

        return when (
            val outcome = stitcher.stitchSession(
                sessionId = sessionId,
                frames = manifest.frames,
                config = StitchConfig(outputWidthPx = outWidth, outputHeightPx = outHeight)
            ) { progress, stage ->
                setProgressAsync(
                    workDataOf(
                        KEY_PROGRESS to progress,
                        KEY_STAGE to stage
                    )
                )
            }
        ) {
            is StitchState.Success -> {
                storage.saveManifest(manifest.copy(stitchedPanoramaFile = outcome.outputFile.name))
                Result.success(
                    Data.Builder()
                        .putString(KEY_OUTPUT_PATH, outcome.outputFile.absolutePath)
                        .putInt(KEY_OUTPUT_WIDTH, outcome.widthPx)
                        .putInt(KEY_OUTPUT_HEIGHT, outcome.heightPx)
                        .build()
                )
            }
            is StitchState.Error -> Result.failure(workDataOf(KEY_ERROR to outcome.message))
            StitchState.Cancelled -> Result.failure(workDataOf(KEY_ERROR to "Stitching cancelled"))
            else -> Result.failure()
        }
    }

    companion object {
        const val KEY_SESSION_ID = "session_id"
        const val KEY_OUTPUT_WIDTH = "output_width"
        const val KEY_OUTPUT_HEIGHT = "output_height"
        const val KEY_OUTPUT_PATH = "output_path"
        const val KEY_PROGRESS = "progress"
        const val KEY_STAGE = "stage"
        const val KEY_ERROR = "error"
    }
}
