package ru.urbelyx.staff.work

import android.content.Context
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

/** Сканер QR-кода входа. В тестах подменяется; без сканера экран оставляет только ввод цифр. */
fun interface LoginQrScanner {
    /** onResult(null) — человек закрыл сканер; onUnavailable — сканера на телефоне нет (например, без сервисов Google). */
    fun scan(context: Context, onResult: (String?) -> Unit, onUnavailable: () -> Unit)
}

/**
 * Сканер Google Play services: камеру открывает система, приложению не нужно разрешение на камеру
 * и оно получает только текст QR-кода, без изображения.
 */
object GmsLoginQrScanner : LoginQrScanner {
    override fun scan(context: Context, onResult: (String?) -> Unit, onUnavailable: () -> Unit) {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        runCatching { GmsBarcodeScanning.getClient(context, options).startScan() }
            .onFailure { onUnavailable(); return }
            .getOrThrow()
            .addOnSuccessListener { barcode -> onResult(barcode.rawValue) }
            .addOnCanceledListener { onResult(null) }
            .addOnFailureListener { onUnavailable() }
    }
}
