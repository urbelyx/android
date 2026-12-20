package ru.urbelyx.app.tasks.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Сканер QR-кода входа из Google Play services: камеру открывает система, разрешение на камеру приложению
 * не нужно, приходит только текст. onText(null) — человек закрыл сканер; onUnavailable — сканера на телефоне нет.
 */
internal fun scanLoginQr(context: Context, onText: (String?) -> Unit, onUnavailable: () -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
    val task = runCatching { GmsBarcodeScanning.getClient(context, options).startScan() }.getOrElse { onUnavailable(); return }
    task.addOnSuccessListener { onText(it.rawValue) }
        .addOnCanceledListener { onText(null) }
        .addOnFailureListener { onUnavailable() }
}

/** QR-код из текста: чёрное на белом, с полем, чтобы камера уверенно читала (перенесено из старого приложения). */
internal fun qrBitmap(text: String, sizePx: Int = 512): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(matrix.width * matrix.height) { i ->
        if (matrix[i % matrix.width, i / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
