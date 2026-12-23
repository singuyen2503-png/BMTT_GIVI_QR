package com.example.givixi.printer

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.givixi.data.Ticket
import com.example.givixi.data.TicketRepository
import com.example.givixi.data.VehicleType
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.File
import java.text.DecimalFormat

object TicketImage {
    private const val WIDTH = 760
    private const val ALBUM = "GIVI"

    fun render(ticket: Ticket): Bitmap {
        val token = ticket.qrToken.takeUnless { ticket.isCancelled || it.isNullOrEmpty() }
        val qr = token?.let {
            QRCodeWriter().encode(it, BarcodeFormat.QR_CODE, WIDTH - 60, WIDTH - 60, mapOf(EncodeHintType.MARGIN to 4))
        }
        val bmp = Bitmap.createBitmap(WIDTH, if (qr != null) 1200 else 520, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp).apply { drawColor(Color.WHITE) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textAlign = Paint.Align.CENTER }
        var y = 0f
        fun line(text: String, size: Float, bold: Boolean = false, gap: Float = 16f) {
            paint.textSize = size
            paint.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val width = paint.measureText(text)
            if (width > WIDTH - 40) paint.textSize = size * (WIDTH - 40) / width
            y += size + gap
            canvas.drawText(text, WIDTH / 2f, y, paint)
        }

        line("GIVI - NHA CHUNG", 40f, true, 24f)
        line("VÉ XE GỬI", 32f)
        line(ticket.ticketCode, 66f, true, 24f)
        val price = DecimalFormat("#,###đ").format(ticket.price)
        line("${ticket.vehicleType.displayName}, $price", 34f)
        if (ticket.vehicleType == VehicleType.MOTORBIKE && !ticket.licensePlateLast3.isNullOrBlank())
            line("Biển số: *** - ${ticket.licensePlateLast3}", 40f, true)
        line("Giờ vào: ${TicketRepository.formatTimestamp(ticket.timestamp)}", 30f)
        if (ticket.isCancelled) line("[ VÉ LỖI ]", 48f, true, 24f)
        if (qr != null) {
            val top = y.toInt() + 10
            val pixels = IntArray(qr.width * qr.height) { if (qr[it % qr.width, it / qr.width]) Color.BLACK else Color.WHITE }
            canvas.drawBitmap(Bitmap.createBitmap(pixels, qr.width, qr.height, Bitmap.Config.ARGB_8888),
                (WIDTH - qr.width) / 2f, top.toFloat(), null)
            y = (top + qr.height).toFloat()
            line("QR ký số, chỉ dùng 1 lần khi lấy xe", 28f, gap = 0f)
        }
        return bmp
    }

    fun save(context: Context, ticket: Ticket, bitmap: Bitmap): Uri {
        val name = "VE_${ticket.ticketCode.replace('Đ', 'D')}.png"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), ALBUM).apply { mkdirs() }
            val file = File(dir, name)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        val resolver = context.contentResolver
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val folder = "${Environment.DIRECTORY_PICTURES}/$ALBUM/"

        val old = resolver.query(images, arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.DISPLAY_NAME} = ? AND ${MediaStore.Images.Media.RELATIVE_PATH} = ?",
            arrayOf(name, folder), null)?.use { if (it.moveToFirst()) ContentUris.withAppendedId(images, it.getLong(0)) else null }
        val uri = old ?: checkNotNull(resolver.insert(images, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, folder)
        })) { "không tạo được tệp ảnh" }
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return uri
    }
}
