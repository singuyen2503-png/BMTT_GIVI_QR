package com.example.givixi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.givixi.data.ShiftSummary
import com.example.givixi.data.TicketRepository
import java.text.DecimalFormat

@Composable
fun ShiftSummaryDialog(
    summary: ShiftSummary,
    isPrinterConnected: Boolean,
    onPrintSummary: () -> Unit,
    onConfirmHandoverAndNextSession: () -> Unit,
    onDismiss: () -> Unit
) {
    val currencyFormat = DecimalFormat("#,###đ")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "TRUNG TÂM GIÁO DỤC 59",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.Gray
                )
                Text(
                    text = "📋 BÀN GIAO CA (ĐỢT ${summary.currentSessionNumber})",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFC62828)
                )
                Text(
                    text = "Ngày: ${TicketRepository.getCurrentDisplayDateStr()}",
                    fontSize = 12.sp,
                    color = Color.Gray
                )
            }
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Divider()
                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Chi Tiết Đợt ${summary.currentSessionNumber} Hiện Tại:",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1565C0)
                )
                Spacer(modifier = Modifier.height(6.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("⚡ XE ĐIỆN", fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                            Text("${summary.electricCount} vé", fontWeight = FontWeight.ExtraBold, color = Color(0xFF1565C0))
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("Dải vé: ${summary.electricStartCode ?: "N/A"} ➔ ${summary.electricEndCode ?: "N/A"}", fontSize = 11.sp)
                        Text("Thành tiền: ${currencyFormat.format(summary.electricTotalMoney)}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("🏍️ XE MÁY", fontWeight = FontWeight.Bold, color = Color(0xFFE65100))
                            Text("${summary.motorbikeCount} vé", fontWeight = FontWeight.ExtraBold, color = Color(0xFFE65100))
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text("Dải vé: ${summary.motorbikeStartCode ?: "N/A"} ➔ ${summary.motorbikeEndCode ?: "N/A"}", fontSize = 11.sp)
                        Text("Thành tiền: ${currencyFormat.format(summary.motorbikeTotalMoney)}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                if (summary.cancelledCount > 0) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("🚫 SỐ VÉ LỖI", fontWeight = FontWeight.Bold, color = Color(0xFFC62828))
                            Text("${summary.cancelledCount} vé", fontWeight = FontWeight.ExtraBold, color = Color(0xFFC62828))
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (summary.completedSessions.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Lịch Sử Các Đợt Đã Bàn Giao Trong Ngày:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF2E7D32)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    LazyColumn(modifier = Modifier.height(100.dp)) {
                        items(summary.completedSessions) { record ->
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("✓ Đợt ${record.sessionNumber} (${record.totalTickets} vé)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text(currencyFormat.format(record.totalMoney), fontSize = 12.sp, fontWeight = FontWeight.Black, color = Color(0xFF1B5E20))
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Divider()
                Spacer(modifier = Modifier.height(8.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("TIỀN BÀN GIAO ĐỢT ${summary.currentSessionNumber}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                        Text(
                            text = currencyFormat.format(summary.totalMoney),
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFF1B5E20)
                        )
                        Text(
                            text = "Vé hợp lệ: ${summary.electricCount + summary.motorbikeCount} vé | Đã phát: ${summary.totalTickets} vé",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        },
        confirmButton = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        onConfirmHandoverAndNextSession()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                    modifier = Modifier.fillMaxWidth(),
                    enabled = summary.totalTickets > 0
                ) {
                    Text("✅ Bàn Giao Ca & Chuyển Đợt Mới", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(4.dp))

                OutlinedButton(
                    onClick = {
                        onPrintSummary()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("🖨️ Chỉ in lại phiếu K57")
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Đóng")
            }
        }
    )
}
