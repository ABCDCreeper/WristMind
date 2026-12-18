package com.wristmind.app.lan

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

data class QrMatrix(
    val size: Int,
    val bits: BooleanArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return size == other.size && bits.contentEquals(other.bits)
    }

    override fun hashCode(): Int {
        var result = size
        result = 31 * result + bits.contentHashCode()
        return result
    }
}

object QrCodeMatrix {
    fun encode(text: String): QrMatrix {
        require(text.isNotEmpty()) { "QR 内容不能为空" }
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 1
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val width = matrix.width
        val height = matrix.height
        val size = maxOf(width, height)
        val bits = BooleanArray(size * size)
        for (y in 0 until height) {
            val rowOffset = y * size
            for (x in 0 until width) {
                bits[rowOffset + x] = matrix.get(x, y)
            }
        }
        return QrMatrix(size = size, bits = bits)
    }
}
