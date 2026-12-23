package com.example.givixi.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.givixi.printer.ThermalPrinterManager

@SuppressLint("MissingPermission")
@Composable
fun PrinterSettingsDialog(
    printerManager: ThermalPrinterManager,
    isPrinterConnected: Boolean,
    connectedDeviceName: String?,
    autoPrintEnabled: Boolean,
    onToggleAutoPrint: (Boolean) -> Unit,
    onConnectDevice: (BluetoothDevice) -> Unit,
    onDisconnect: () -> Unit,
    onDismiss: () -> Unit
) {
    val pairedDevices = printerManager.getPairedDevices()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "🖨️ Cài Đặt Máy In K57",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Tự động in vé", fontWeight = FontWeight.Bold)
                        Text("In hóa đơn K57 ngay khi tạo vé", fontSize = 12.sp, color = Color.Gray)
                    }
                    Switch(
                        checked = autoPrintEnabled,
                        onCheckedChange = onToggleAutoPrint
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isPrinterConnected) Color(0xFFE8F5E9) else Color(0xFFFFEBEE)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = if (isPrinterConnected) "Đã kết nối: ${connectedDeviceName ?: "Máy in"}" else "Chưa kết nối máy in",
                                fontWeight = FontWeight.Bold,
                                color = if (isPrinterConnected) Color(0xFF2E7D32) else Color(0xFFC62828)
                            )
                            Text(
                                text = if (isPrinterConnected) "Sẵn sàng in hóa đơn" else "Chọn máy in Bluetooth bên dưới",
                                fontSize = 12.sp
                            )
                        }
                        if (isPrinterConnected) {
                            TextButton(onClick = onDisconnect) {
                                Text("Ngắt kết nối", color = Color.Red, fontSize = 12.sp)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Danh sách thiết bị Bluetooth đã ghép nối:",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Spacer(modifier = Modifier.height(8.dp))

                if (pairedDevices.isEmpty()) {
                    Text(
                        text = "Không tìm thấy máy in Bluetooth nào. Vui lòng bật Bluetooth và ghép nối máy in POS trong cài đặt máy.",
                        fontSize = 13.sp,
                        color = Color.Gray,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(pairedDevices) { device ->
                            val deviceName = try { device.name ?: device.address } catch (e: Exception) { device.address }
                            val isThisConnected = isPrinterConnected && (connectedDeviceName == deviceName || connectedDeviceName == device.address)

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable {
                                        if (!isThisConnected) {
                                            onConnectDevice(device)
                                        }
                                    },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isThisConnected) Color(0xFFC8E6C9) else MaterialTheme.colorScheme.surfaceVariant
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(deviceName, fontWeight = FontWeight.Bold)
                                        Text(device.address, fontSize = 11.sp, color = Color.Gray)
                                    }
                                    if (isThisConnected) {
                                        Text("✓ Đang dùng", color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold)
                                    } else {
                                        Button(
                                            onClick = { onConnectDevice(device) },
                                            modifier = Modifier.height(36.dp)
                                        ) {
                                            Text("Kết nối", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Đóng")
            }
        }
    )
}
