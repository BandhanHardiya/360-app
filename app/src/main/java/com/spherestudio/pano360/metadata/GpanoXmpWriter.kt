package com.spherestudio.pano360.metadata

import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Injects standard Google Photo Sphere (GPano) XMP RDF metadata into a JPEG file
 * (`ProjectionType="equirectangular"`) inside the APP1 segment without recompressing pixels.
 */
object GpanoXmpWriter {

    private const val XMP_HEADER = "http://ns.adobe.com/xap/1.0/\u0000"

    fun buildGpanoXmpXml(
        widthPx: Int,
        heightPx: Int,
        initialHeadingDeg: Float = 0f,
        softwareName: String = "SphereForge 360 Android"
    ): String {
        val normalizedHeading = ((initialHeadingDeg % 360f) + 360f) % 360f
        return """<?xpacket begin="﻿" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/">
  <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
    <rdf:Description rdf:about=""
      xmlns:GPano="http://ns.google.com/photos/1.0/panorama/">
      <GPano:UsePanoramaViewer>True</GPano:UsePanoramaViewer>
      <GPano:CaptureSoftware>$softwareName</GPano:CaptureSoftware>
      <GPano:StitchingSoftware>$softwareName</GPano:StitchingSoftware>
      <GPano:ProjectionType>equirectangular</GPano:ProjectionType>
      <GPano:FullPanoWidthPixels>$widthPx</GPano:FullPanoWidthPixels>
      <GPano:FullPanoHeightPixels>$heightPx</GPano:FullPanoHeightPixels>
      <GPano:CroppedAreaImageWidthPixels>$widthPx</GPano:CroppedAreaImageWidthPixels>
      <GPano:CroppedAreaImageHeightPixels>$heightPx</GPano:CroppedAreaImageHeightPixels>
      <GPano:CroppedAreaLeftPixels>0</GPano:CroppedAreaLeftPixels>
      <GPano:CroppedAreaTopPixels>0</GPano:CroppedAreaTopPixels>
      <GPano:PoseHeadingDegrees>${"%.2f".format(normalizedHeading)}</GPano:PoseHeadingDegrees>
      <GPano:PosePitchDegrees>0.0</GPano:PosePitchDegrees>
      <GPano:PoseRollDegrees>0.0</GPano:PoseRollDegrees>
    </rdf:Description>
  </rdf:RDF>
</x:xmpmeta>
<?xpacket end="w"?>"""
    }

    suspend fun writeGpanoMetadata(
        jpegFile: File,
        widthPx: Int,
        heightPx: Int,
        initialHeadingDeg: Float = 0f
    ) = withContext(Dispatchers.IO) {
        require(jpegFile.exists()) { "JPEG file does not exist: ${jpegFile.absolutePath}" }

        // First set standard EXIF tags via ExifInterface
        val exif = ExifInterface(jpegFile.absolutePath)
        exif.setAttribute(ExifInterface.TAG_SOFTWARE, "SphereForge 360 Android")
        exif.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, widthPx.toString())
        exif.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, heightPx.toString())
        exif.saveAttributes()

        val rawBytes = jpegFile.readBytes()
        require(rawBytes.size >= 4 && rawBytes[0] == 0xFF.toByte() && rawBytes[1] == 0xD8.toByte()) {
            "Invalid JPEG SOI header"
        }

        val xmpBody = (XMP_HEADER + buildGpanoXmpXml(widthPx, heightPx, initialHeadingDeg))
            .toByteArray(StandardCharsets.UTF_8)
        val segmentLength = xmpBody.size + 2
        require(segmentLength <= 0xFFFF) { "XMP payload exceeds 64KB APP1 segment limit" }

        val out = ByteArrayOutputStream(rawBytes.size + segmentLength + 8)
        // Write JPEG SOI (0xFF 0xD8)
        out.write(0xFF)
        out.write(0xD8)

        // Insert APP1 XMP segment immediately after SOI
        out.write(0xFF)
        out.write(0xE1)
        out.write((segmentLength ushr 8) and 0xFF)
        out.write(segmentLength and 0xFF)
        out.write(xmpBody)

        // Copy remainder of JPEG skipping SOI
        out.write(rawBytes, 2, rawBytes.size - 2)
        jpegFile.writeBytes(out.toByteArray())
    }
}
