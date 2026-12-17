package com.spherestudio.pano360.viewer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates an inward-facing UV sphere mesh so an equirectangular 2:1 texture
 * maps cleanly around the camera placed at the sphere origin.
 */
class SphereMesh(
    latSegments: Int = 48,
    lonSegments: Int = 96,
    radius: Float = 10f
) {
    val vertexBuffer: FloatBuffer
    val texCoordBuffer: FloatBuffer
    val indexBuffer: ShortBuffer
    val indexCount: Int

    init {
        val vertexCount = (latSegments + 1) * (lonSegments + 1)
        val vertices = FloatArray(vertexCount * 3)
        val texCoords = FloatArray(vertexCount * 2)
        val indices = ShortArray(latSegments * lonSegments * 6)

        var vIdx = 0
        var tIdx = 0
        for (lat in 0..latSegments) {
            val v = lat.toFloat() / latSegments.toFloat()
            val phi = v * PI.toFloat()
            val sinPhi = sin(phi)
            val cosPhi = cos(phi)

            for (lon in 0..lonSegments) {
                val u = lon.toFloat() / lonSegments.toFloat()
                val theta = u * (2f * PI.toFloat())

                val x = radius * sinPhi * sin(theta)
                val y = radius * cosPhi
                val z = radius * sinPhi * cos(theta)

                vertices[vIdx++] = x
                vertices[vIdx++] = y
                vertices[vIdx++] = z

                // Flip U horizontally for inward viewing so left-to-right matches real-world yaw
                texCoords[tIdx++] = 1f - u
                texCoords[tIdx++] = v
            }
        }

        var iIdx = 0
        val rowStride = lonSegments + 1
        for (lat in 0 until latSegments) {
            for (lon in 0 until lonSegments) {
                val first = (lat * rowStride + lon).toShort()
                val second = ((lat + 1) * rowStride + lon).toShort()
                // Inward winding order
                indices[iIdx++] = first
                indices[iIdx++] = (first + 1).toShort()
                indices[iIdx++] = second

                indices[iIdx++] = second
                indices[iIdx++] = (first + 1).toShort()
                indices[iIdx++] = (second + 1).toShort()
            }
        }
        indexCount = indices.size

        vertexBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(vertices); position(0)
            }
        texCoordBuffer = ByteBuffer.allocateDirect(texCoords.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
                put(texCoords); position(0)
            }
        indexBuffer = ByteBuffer.allocateDirect(indices.size * 2)
            .order(ByteOrder.nativeOrder()).asShortBuffer().apply {
                put(indices); position(0)
            }
    }
}
