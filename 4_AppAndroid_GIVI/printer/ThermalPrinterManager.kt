package com.example.givixi.printer

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import com.example.givixi.data.ShiftSummary
import com.example.givixi.data.Ticket
import com.example.givixi.data.TicketRepository
import com.example.givixi.data.VehicleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.nio.charset.Charset
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ThermalPrinterManager(private val context: Context) {

    companion object {
        private const val TAG = "ThermalPrinterManager"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-0000-0000-0000507F9415")

        private const val TRANSACTION_SEND_RAW_DATA = 11

        private val ESC_INIT = byteArrayOf(0x1B, 0x40)
        private val ESC_ALIGN_CENTER = byteArrayOf(0x1B, 0x61, 0x01)
        private val ESC_ALIGN_LEFT = byteArrayOf(0x1B, 0x61, 0x00)
        private val ESC_BOLD_ON = byteArrayOf(0x1B, 0x45, 0x01)
        private val ESC_BOLD_OFF = byteArrayOf(0x1B, 0x45, 0x00)
        private val ESC_TXT_DOUBLE_SIZE = byteArrayOf(0x1D, 0x21, 0x11)
        private val ESC_TXT_NORMAL_SIZE = byteArrayOf(0x1D, 0x21, 0x00)
        private val ESC_FEED_PAPER = byteArrayOf(0x1B, 0x64, 0x03)
        private val ESC_CUT_PAPER = byteArrayOf(0x1D, 0x56, 0x42, 0x00)

        fun qrCommand(data: String): ByteArray {
            val bytes = data.toByteArray(Charsets.US_ASCII)
            val moduleSize: Byte = if (bytes.size > 350) 4 else 5
            val storeLen = bytes.size + 3
            return byteArrayOf(0x1D, 0x28, 0x6B, 0x04, 0x00, 0x31, 0x41, 0x32, 0x00) +
                byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x43, moduleSize) +
                byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x45, 0x31) +
                byteArrayOf(0x1D, 0x28, 0x6B, (storeLen and 0xff).toByte(), (storeLen shr 8).toByte(), 0x31, 0x50, 0x30) +
                bytes +
                byteArrayOf(0x1D, 0x28, 0x6B, 0x03, 0x00, 0x31, 0x51, 0x30)
        }
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy { BluetoothAdapter.getDefaultAdapter() }
    private var connectedDevice: BluetoothDevice? = null
    private var bluetoothSocket: BluetoothSocket? = null
    private var sunmiBinder: IBinder? = null

    init {
        bindSunmiPrinterService()
    }

    private fun isSunmiDevice(): Boolean {
        val brand = Build.BRAND.uppercase(Locale.getDefault())
        val manufacturer = Build.MANUFACTURER.uppercase(Locale.getDefault())
        val model = Build.MODEL.uppercase(Locale.getDefault())
        return brand.contains("SUNMI") || manufacturer.contains("SUNMI") || model.contains("SUNMI")
    }

    private fun bindSunmiPrinterService() {
        if (isSunmiDevice()) {
            try {
                val intent = Intent()
                intent.setPackage("woyou.aidl.mServiceService")
                intent.action = "woyou.aidl.mServiceService"
                context.bindService(intent, object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                        Log.d(TAG, "Sunmi Printer Service connected via IBinder!")
                        sunmiBinder = service
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        Log.d(TAG, "Sunmi Printer Service disconnected.")
                        sunmiBinder = null
                    }
                }, Context.BIND_AUTO_CREATE)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to bind Sunmi Printer Service: ${e.message}")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<BluetoothDevice> {
        return try {
            bluetoothAdapter?.bondedDevices?.toList() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connectPrinter(device: BluetoothDevice): Boolean = withContext(Dispatchers.IO) {
        try {
            disconnectPrinter()
            val socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
            bluetoothAdapter?.cancelDiscovery()
            socket.connect()
            bluetoothSocket = socket
            connectedDevice = device
            true
        } catch (e: Exception) {
            Log.e(TAG, "Connection failed: ${e.message}")
            disconnectPrinter()
            false
        }
    }

    fun disconnectPrinter() {
        try {
            bluetoothSocket?.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error closing socket", e)
        } finally {
            bluetoothSocket = null
            connectedDevice = null
        }
    }

    fun isConnected(): Boolean {
        return (bluetoothSocket?.isConnected == true) || (sunmiBinder != null) || isSunmiDevice()
    }

    fun getConnectedDeviceName(): String? {
        if (isSunmiDevice()) return "Máy in Sunmi V2 Pro"
        @SuppressLint("MissingPermission")
        return connectedDevice?.name ?: connectedDevice?.address
    }

    suspend fun printTicket(ticket: Ticket): Boolean = withContext(Dispatchers.IO) {
        val bytes = buildTicketBytes(ticket)
        sendRawBytes(bytes)
    }

    suspend fun printShiftSummary(summary: ShiftSummary, auditCode: String? = null): Boolean = withContext(Dispatchers.IO) {
        val bytes = buildShiftSummaryBytes(summary, auditCode)
        sendRawBytes(bytes)
    }

    private fun sendRawBytes(bytes: ByteArray): Boolean {
        var success = false

        val binder = sunmiBinder
        if (binder != null && binder.isBinderAlive) {
            val dataParcel = Parcel.obtain()
            val replyParcel = Parcel.obtain()
            try {
                dataParcel.writeInterfaceToken("woyou.aidl.mServiceService.IWoyouService")
                dataParcel.writeByteArray(bytes)
                dataParcel.writeStrongBinder(null)
                binder.transact(TRANSACTION_SEND_RAW_DATA, dataParcel, replyParcel, 0)
                replyParcel.readException()
                success = true
                Log.d(TAG, "Sunmi IBinder transact succeeded!")
            } catch (e: Exception) {
                Log.e(TAG, "Sunmi IBinder transact error: ${e.message}")
            } finally {
                dataParcel.recycle()
                replyParcel.recycle()
            }
        }

        if (isSunmiDevice()) {
            try {
                val intent = Intent("com.sunmi.printer.action.SEND_RAW_DATA")
                intent.putExtra("data", bytes)
                context.sendBroadcast(intent)
                success = true
            } catch (e: Exception) {
                Log.e(TAG, "Sunmi broadcast error: ${e.message}")
            }
        }

        val socket = bluetoothSocket
        if (socket != null && socket.isConnected) {
            return try {
                val outStream: OutputStream = socket.outputStream
                outStream.write(bytes)
                outStream.flush()
                true
            } catch (e: Exception) {
                Log.e(TAG, "Write error: ${e.message}")
                false
            }
        }

        return success
    }

    private fun buildTicketBytes(ticket: Ticket): ByteArray {
        val buffer = mutableListOf<Byte>()

        fun add(arr: ByteArray) {
            for (b in arr) buffer.add(b)
        }

        val encoding = Charset.forName("Cp1258")

        fun addStr(str: String) {
            val bytes = str.toByteArray(encoding)
            for (b in bytes) buffer.add(b)
        }

        val currencyFormat = DecimalFormat("#,###đ")
        val formattedPrice = currencyFormat.format(ticket.price)

        add(ESC_INIT)
        add(ESC_ALIGN_CENTER)
        add(ESC_BOLD_ON)
        addStr("GIVI - NHA CHUNG\n")
        addStr("VÉ XE GỬI\n")
        add(ESC_BOLD_OFF)
        addStr("================================\n")

        add(ESC_ALIGN_CENTER)
        add(ESC_BOLD_ON)
        add(ESC_TXT_DOUBLE_SIZE)
        addStr("${ticket.ticketCode}\n")
        add(ESC_TXT_NORMAL_SIZE)
        add(ESC_BOLD_OFF)
        addStr("--------------------------------\n")

        add(ESC_ALIGN_LEFT)
        addStr("Loại xe : ${ticket.vehicleType.displayName.uppercase()} ($formattedPrice)\n")
        if (ticket.vehicleType == VehicleType.MOTORBIKE && !ticket.licensePlateLast3.isNullOrBlank()) {
            add(ESC_BOLD_ON)
            addStr("Biển số : *** - ${ticket.licensePlateLast3}\n")
            add(ESC_BOLD_OFF)
        }
        addStr("Giờ vào  : ${TicketRepository.formatTimestamp(ticket.timestamp)}\n")
        if (ticket.isCancelled) {
            add(ESC_BOLD_ON)
            addStr("Trạng thái: [ VÉ LỖI ]\n")
            add(ESC_BOLD_OFF)
        }
        addStr("--------------------------------\n")

        if (!ticket.qrToken.isNullOrEmpty() && !ticket.isCancelled) {
            add(ESC_ALIGN_CENTER)
            add(qrCommand(ticket.qrToken))
            addStr("\nQR ký số - chỉ dùng 1 lần khi lấy xe\n")
            addStr("--------------------------------\n")
        }

        add(ESC_ALIGN_CENTER)
        addStr("Quý khách vui lòng giữ vé!\n")
        addStr("================================\n")
        add(ESC_FEED_PAPER)
        add(ESC_CUT_PAPER)

        return buffer.toByteArray()
    }

    private fun buildShiftSummaryBytes(summary: ShiftSummary, auditCode: String?): ByteArray {
        val buffer = mutableListOf<Byte>()

        fun add(arr: ByteArray) {
            for (b in arr) buffer.add(b)
        }

        val encoding = Charset.forName("Cp1258")

        fun addStr(str: String) {
            val bytes = str.toByteArray(encoding)
            for (b in bytes) buffer.add(b)
        }

        val currencyFormat = DecimalFormat("#,###đ")
        val timeNowStr = SimpleDateFormat("HH:mm - dd/MM/yyyy", Locale.getDefault()).format(Date())

        add(ESC_INIT)
        add(ESC_ALIGN_CENTER)
        add(ESC_BOLD_ON)
        addStr("GIVI - NHA CHUNG\n")
        addStr("PHIẾU BÀN GIAO CA (ĐỢT ${summary.currentSessionNumber})\n")
        add(ESC_BOLD_OFF)
        addStr("================================\n")

        add(ESC_ALIGN_LEFT)
        addStr("Thời gian : $timeNowStr\n")
        addStr("--------------------------------\n")

        add(ESC_BOLD_ON)
        addStr("1. XE ĐIỆN:\n")
        add(ESC_BOLD_OFF)
        addStr("   - Số lượng  : ${summary.electricCount} vé\n")
        addStr("   - Vé đầu    : ${summary.electricStartCode ?: "Không có"}\n")
        addStr("   - Vé cuối   : ${summary.electricEndCode ?: "Không có"}\n")
        addStr("   - Thành tiền: ${currencyFormat.format(summary.electricTotalMoney)}\n\n")

        add(ESC_BOLD_ON)
        addStr("2. XE MÁY:\n")
        add(ESC_BOLD_OFF)
        addStr("   - Số lượng  : ${summary.motorbikeCount} vé\n")
        addStr("   - Vé đầu    : ${summary.motorbikeStartCode ?: "Không có"}\n")
        addStr("   - Vé cuối   : ${summary.motorbikeEndCode ?: "Không có"}\n")
        addStr("   - Thành tiền: ${currencyFormat.format(summary.motorbikeTotalMoney)}\n\n")

        add(ESC_BOLD_ON)
        addStr("3. SỐ VÉ LỖI: ${summary.cancelledCount} vé\n")
        add(ESC_BOLD_OFF)
        addStr("--------------------------------\n")

        add(ESC_BOLD_ON)
        addStr("TỔNG VÉ HỢP LỆ: ${summary.electricCount + summary.motorbikeCount} vé\n")
        add(ESC_TXT_DOUBLE_SIZE)
        addStr("TỔNG TIỀN     : ${currencyFormat.format(summary.totalMoney)}\n")
        add(ESC_TXT_NORMAL_SIZE)
        add(ESC_BOLD_OFF)
        addStr("================================\n\n")

        add(ESC_ALIGN_LEFT)
        if (auditCode != null) addStr("Mã nhật ký: $auditCode\n\n")
        addStr("Chữ ký NV              Chữ ký BQL\n\n\n\n")
        add(ESC_FEED_PAPER)
        add(ESC_CUT_PAPER)

        return buffer.toByteArray()
    }
}
