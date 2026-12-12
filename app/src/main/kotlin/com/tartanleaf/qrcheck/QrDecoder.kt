package com.tartanleaf.qrcheck

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

/** A decoder belongs to one analyzer thread. Camera buffers never leave that thread. */
class QrDecoder {
    private val reader = QRCodeReader()
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true)

    fun decode(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int, pixelStride: Int): String? {
        val plane = buffer.duplicate()
        val offset = plane.position()
        val last = offset.toLong() + (height - 1L) * rowStride + (width - 1L) * pixelStride
        if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0 || last >= plane.limit()) return null
        val luminance = ByteArray(width * height)
        for (row in 0 until height) {
            val start = offset + row * rowStride
            if (pixelStride == 1) {
                plane.position(start)
                plane.get(luminance, row * width, width)
            } else {
                for (column in 0 until width) {
                    luminance[row * width + column] = plane.get(start + column * pixelStride)
                }
            }
        }
        val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
        return try {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        } catch (_: ReaderException) {
            null
        } finally {
            reader.reset()
        }
    }
}
