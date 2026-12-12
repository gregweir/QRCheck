package com.tartanleaf.qrcheck

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

class QrDecoderTest {
    @Test fun decodesEverySupportedKindFromPaddedAndRotatedLuminance() {
        val codes = linkedMapOf(
            "https://example.org/?utm_source=demo" to Kind.WEB,
            "A good day for radio.\nÀ demain! " to Kind.TEXT,
            "WIFI:T:WPA;S:Club Net;P:testwell123;;" to Kind.WIFI,
            "BEGIN:VCARD\nFN:Sam Example\nEND:VCARD" to Kind.CONTACT,
            "MECARD:N:Example,Sam;;" to Kind.CONTACT,
            "tel:+15550123456" to Kind.PHONE,
            "sms:+15550123456?body=Hello%2Bthere" to Kind.SMS,
            "mailto:hello@example.org" to Kind.EMAIL
        )
        val decoder = QrDecoder()
        val size = 180
        val stride = 384
        for ((text, kind) in codes) {
            val qr = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
                mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
            val frame = ByteBuffer.allocate(stride * size + 3)
            frame.position(3)
            for (y in 0 until size) for (x in 0 until size) {
                frame.put(3 + y * stride + x * 2, if (qr[y, size - x - 1]) 0 else -1)
            }
            val decoded = decoder.decode(frame, size, size, stride, 2)
            assertEquals(text, decoded)
            assertEquals(kind, Payload.inspect(requireNotNull(decoded)).kind)
            assertEquals(3, frame.position())
        }
    }

    @Test fun blankOrTruncatedFramesAreIgnored() {
        val decoder = QrDecoder()
        assertNull(decoder.decode(ByteBuffer.allocate(64), 8, 8, 8, 1))
        assertNull(decoder.decode(ByteBuffer.allocate(10), 8, 8, 8, 1))
    }
}
