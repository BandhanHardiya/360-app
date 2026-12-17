package com.spherestudio.pano360.capture

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Manages organized per-session storage directories, caps intermediate frame
 * resolution (~2000px long edge) with EXIF upright normalization, and persists pose JSON.
 */
class SessionStorage(private val context: Context) {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    fun getSessionsRootDir(): File =
        File(context.filesDir, "pano_sessions").apply { mkdirs() }

    fun getSessionDir(sessionId: String): File =
        File(getSessionsRootDir(), sessionId).apply { mkdirs() }

    fun getFramesDir(sessionId: String): File =
        File(getSessionDir(sessionId), "frames").apply { mkdirs() }

    fun getOutputPanoramaFile(sessionId: String): File =
        File(getSessionDir(sessionId), "panorama_${sessionId}_gpano.jpg")

    suspend fun normalizeAndStoreFrame(
        sessionId: String,
        rawImageFile: File,
        targetFileName: String,
        maxLongEdgePx: Int = 2000
    ): Pair<File, Pair<Int, Int>> = withContext(Dispatchers.IO) {
        val exif = ExifInterface(rawImageFile.absolutePath)
        val orientation = exif.getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(rawImageFile.absolutePath, boundsOpts)

        val rawLongEdge = max(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
        var inSampleSize = 1
        while (rawLongEdge / (inSampleSize * 2) >= maxLongEdgePx) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(rawImageFile.absolutePath, decodeOpts)
            ?: error("Unable to decode captured JPEG: ${rawImageFile.name}")

        val transformed = applyExifAndCapScale(decoded, orientation, maxLongEdgePx)
        if (transformed !== decoded) decoded.recycle()

        val destFile = File(getFramesDir(sessionId), targetFileName)
        FileOutputStream(destFile).use { out ->
            transformed.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        val dims = transformed.width to transformed.height
        transformed.recycle()
        rawImageFile.delete()

        destFile to dims
    }

    suspend fun saveManifest(manifest: SessionManifest) = withContext(Dispatchers.IO) {
        val file = File(getSessionDir(manifest.sessionId), "session_manifest.json")
        file.writeText(json.encodeToString(manifest))
    }

    suspend fun loadManifest(sessionId: String): SessionManifest? = withContext(Dispatchers.IO) {
        val file = File(getSessionDir(sessionId), "session_manifest.json")
        if (!file.exists()) return@withContext null
        runCatching { json.decodeFromString<SessionManifest>(file.readText()) }.getOrNull()
    }

    suspend fun deleteSession(sessionId: String) = withContext(Dispatchers.IO) {
        getSessionDir(sessionId).deleteRecursively()
    }

    private fun applyExifAndCapScale(
        bitmap: Bitmap,
        exifOrientation: Int,
        maxLongEdgePx: Int
    ): Bitmap {
        val matrix = Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }

        val rotatedLongEdge = max(bitmap.width, bitmap.height)
        if (rotatedLongEdge > maxLongEdgePx) {
            val scale = maxLongEdgePx.toFloat() / rotatedLongEdge.toFloat()
            matrix.postScale(scale, scale)
        }

        return if (matrix.isIdentity) {
            bitmap
        } else {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
    }
}
