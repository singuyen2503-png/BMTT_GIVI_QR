package com.example.givixi.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PriceSettingsDialog(
    currentElectricPrice: Int,
    currentMotorbikePrice: Int,
    isEmailAutoSendEnabled: Boolean,
    currentManagerEmail: String,
    onSave: (electricPrice: Int, motorbikePrice: Int, autoSendEnabled: Boolean, email: String) -> Unit,
    onDismiss: () -> Unit
) {
    var electricPriceInput by remember { mutableStateOf(currentElectricPrice.toString()) }
    var motorbikePriceInput by remember { mutableStateOf(currentMotorbikePrice.toString()) }
    var emailAutoSend by remember { mutableStateOf(isEmailAutoSendEnabled) }
    var emailInput by remember { mutableStateOf(currentManagerEmail) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "⚙️ Cài Đặt Hệ Thống",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFC62828)
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "1. Cài Đặt Giá Vé (VNĐ):",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1565C0)
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = electricPriceInput,
                    onValueChange = { electricPriceInput = it.filter { char -> char.isDigit() } },
                    label = { Text("⚡ Giá vé Xe Điện") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = motorbikePriceInput,
                    onValueChange = { motorbikePriceInput = it.filter { char -> char.isDigit() } },
                    label = { Text("🏍️ Giá vé Xe Máy") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(14.dp))
                Divider()
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "2. Cài Đặt Gửi Email CSV BQL:",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1565C0)
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tự động gửi Email CSV", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Gửi file CSV khi bấm Bàn Giao Ca", fontSize = 11.sp, color = Color.Gray)
                    }
                    Switch(
                        checked = emailAutoSend,
                        onCheckedChange = { emailAutoSend = it }
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { emailInput = it },
                    label = { Text("📧 Email Ban Quản Lý nhận báo cáo") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = emailAutoSend
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val elePrice = electricPriceInput.toIntOrNull() ?: currentElectricPrice
                    val mbPrice = motorbikePriceInput.toIntOrNull() ?: currentMotorbikePrice
                    onSave(elePrice, mbPrice, emailAutoSend, emailInput)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828))
            ) {
                Text("Lưu Cài Đặt", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}
