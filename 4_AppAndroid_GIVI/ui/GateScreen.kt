package com.example.givixi.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.givixi.security.AttackResult
import com.example.givixi.security.AuditCheck
import com.example.givixi.security.AuditEntry
import com.example.givixi.security.Gate
import com.example.givixi.security.GateLogEntry
import com.example.givixi.security.ManagerPin
import com.example.givixi.security.VerifyCode
import com.example.givixi.security.VerifyResult
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

private val OkGreen = Color(0xFF1B5E20)
private val BadRed = Color(0xFFB71C1C)
private val GateMuted = Color(0xFF5B6472)
private val GateIdle = Color(0xFFE2E8F0)

@Composable
fun GateScreen(viewModel: ParkingViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.gateState.collectAsState()
    val manual = rememberTextFieldState()
    var showKeyQr by remember { mutableStateOf(false) }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { res ->
        res.contents?.let { viewModel.onScanned(it) }
    }

    val keyScanLauncher = rememberLauncherForActivityResult(ScanContract()) { res ->
        res.contents?.let { viewModel.onKeyOrCrlScanned(it) }
    }
    fun options(prompt: String) = ScanOptions()
        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        .setPrompt(prompt)
        .setBeepEnabled(true)
        .setOrientationLocked(false)

    LaunchedEffect(state.message) {
        if (state.message != null) { delay(6000); viewModel.clearGateMessage() }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().background(GateIdle, RoundedCornerShape(12.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Gate.entries.forEach { g ->
                    val on = state.gate == g
                    Surface(
                        onClick = { viewModel.setGate(g) },
                        color = if (on) TextDark else Color.Transparent,
                        contentColor = if (on) Color.White else TextDark,
                        shape = RoundedCornerShape(9.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(g.label, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Text(if (g == Gate.EXIT) "Vé lượt, vé tháng" else "Chỉ vé tháng", fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        item { ResultPanel(state.lastResult, state.gate, state.pendingPass != null) }

        state.pendingPass?.let { pass ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = viewModel::confirmPass,
                        colors = ButtonDefaults.buttonColors(containerColor = OkGreen),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(72.dp)
                    ) {
                        Text(if (pass.gate == Gate.ENTRY) "XE ĐÃ VÀO" else "XE ĐÃ RA", fontSize = 24.sp, fontWeight = FontWeight.Black)
                    }
                    OutlinedButton(onClick = viewModel::cancelPass, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Text("Không khớp biển số, huỷ", color = BadRed, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        state.message?.let { msg ->
            item {
                Text(msg, color = Color(0xFF7A4B00), fontWeight = FontWeight.Medium, fontSize = 14.sp,
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFFFF1CC), RoundedCornerShape(10.dp)).padding(12.dp))
            }
        }

        if (state.pendingPass == null) item {
            Button(
                onClick = { scanLauncher.launch(options("Đưa mã QR trên vé vào khung (${state.gate.label.lowercase()})")) },
                colors = ButtonDefaults.buttonColors(containerColor = DeepRed),
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(if (state.lastResult == null) "Quét vé" else "Quét vé tiếp theo", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }

        item {
            OutlinedTextField(
                state = manual,
                label = { Text("Máy quét cầm tay hoặc dán mã vé") },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = CardWhite, unfocusedContainerColor = CardWhite),
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Done,
                    keyboardType = KeyboardType.Uri,
                    autoCorrectEnabled = false,
                    capitalization = KeyboardCapitalization.None
                ),
                onKeyboardAction = {
                    val text = manual.text.toString()
                    if (text.isNotBlank()) { viewModel.onScanned(text); manual.clearText() }
                },
                modifier = Modifier.fillMaxWidth()
            )
        }

        item {
            Panel("Lượt quét gần đây") {
                if (state.log.isEmpty()) Text("Chưa có lượt quét nào", color = GateMuted, fontSize = 13.sp)
                state.log.take(10).forEach { LogRow(it) }
            }
        }

        item {
            Panel("Điểm danh hôm nay (${state.attendance.size})") {
                if (state.attendance.isEmpty()) Text("Chọn Cổng vào rồi quét QR động của vé tháng để điểm danh", color = GateMuted, fontSize = 13.sp)
                state.attendance.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.holder.ifEmpty { a.plate }, fontSize = 14.sp, color = TextDark)
                            if (a.holder.isNotEmpty()) Text("BS ${a.plate}", fontSize = 12.sp, color = GateMuted)
                        }
                        Text("${SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(a.firstIn * 1000))}, ${a.entries} lượt vào",
                            fontSize = 13.sp, color = GateMuted)
                    }
                }
            }
        }

        item {
            Panel("Thử tấn công") {
                Text("Tự tạo vé sửa, vé chụp lại, vé hết hạn, vé khoá giả rồi cho bộ soát vé kiểm tra. Không ảnh hưởng vé thật.",
                    fontSize = 13.sp, color = GateMuted)
                state.attacks.forEach { AttackRow(it) }
                if (state.attacks.isNotEmpty()) Text(
                    "Đúng ${state.attacks.count { it.pass }}/${state.attacks.size} kịch bản, trung bình " +
                        "${"%.2f".format(Locale.ROOT, state.attacks.map { it.elapsedMs }.average())} ms mỗi lần xác minh",
                    fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    color = if (state.attacks.all { it.pass }) OkGreen else BadRed)
                Button(onClick = viewModel::runAttacks, enabled = !state.attacksRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = TextDark), modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.attacks.isEmpty()) "Chạy thử" else "Chạy lại", fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            Panel("Nhật ký chống sửa") {
                Text("Mỗi dòng chứa mã băm của dòng trước và được ký số. Sửa hoặc xoá một dòng là lộ ngay.", fontSize = 13.sp, color = GateMuted)
                state.audit.forEach { AuditRow(it) }
                state.auditReport?.let { r ->
                    val bad = r.real.brokenAt
                    Text(if (bad == null) "Nhật ký nguyên vẹn, ${r.real.total} dòng" else "Nhật ký bị can thiệp từ dòng $bad",
                        fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (bad == null) OkGreen else BadRed)
                    r.edited?.let { TamperRow("Thử sửa dòng ${r.target} trên bản sao", it) }
                    r.deleted?.let { TamperRow("Thử xoá dòng ${r.target} trên bản sao", it) }
                }
                Button(onClick = viewModel::checkAudit, colors = ButtonDefaults.buttonColors(containerColor = TextDark),
                    modifier = Modifier.fillMaxWidth()) { Text("Kiểm tra nhật ký", fontWeight = FontWeight.Bold) }
            }
        }

        item {
            Panel("Khoá tin cậy và danh sách thu hồi") {
                state.trustedKeys.forEach { (kid, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(kid, fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = TextDark)
                            Text("$label, " + (state.crlVersions[kid]?.let { "danh sách thu hồi phiên bản $it" } ?: "chưa có danh sách thu hồi"),
                                fontSize = 12.sp, color = GateMuted)
                        }
                        if (kid != state.ownKid) TextButton(onClick = { viewModel.requestRemoveKey(kid) }) {
                            Text("Xoá", color = BadRed)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(
                        onClick = { keyScanLauncher.launch(options("Quét QR khoá công khai hoặc QR danh sách thu hồi")) },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f)
                    ) { Text("Quét khoá / CRL", fontSize = 13.sp, maxLines = 1) }
                    OutlinedButton(onClick = { showKeyQr = true }, contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.weight(1f)) { Text("QR khoá máy này", fontSize = 13.sp, maxLines = 1) }
                }
            }
        }
    }

    if (showKeyQr) QrDialog(
        title = "Khoá công khai của máy này",
        content = state.ownKeyQr,
        caption = "Mã khoá ${state.ownKid}. Máy soát khác quét mã này để tin cậy vé do máy này ký.",
        onDismiss = { showKeyQr = false }
    )
}

@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(CardWhite, RoundedCornerShape(14.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextDark)
        content()
    }
}

private val STEPS = listOf("Định dạng", "Khoá tin cậy", "Chữ ký số", "Thời hạn", "Thu hồi", "Chống dùng lại")

private fun failedStep(r: VerifyResult): Int = when (r.code) {
    VerifyCode.OK -> STEPS.size
    VerifyCode.BAD_FORMAT -> if (r.payload == null) 0 else 5
    VerifyCode.UNKNOWN_KEY -> 1
    VerifyCode.BAD_SIGNATURE -> 2
    VerifyCode.NOT_YET_VALID, VerifyCode.EXPIRED -> 3
    VerifyCode.REVOKED -> 4
    VerifyCode.REPLAY, VerifyCode.WRONG_GATE, VerifyCode.DYNAMIC_REQUIRED, VerifyCode.BAD_HOLDER_SIG, VerifyCode.STALE_QR -> 5
}

@Composable
private fun CheckSteps(r: VerifyResult) {
    val failed = failedStep(r)
    Column(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(10.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        STEPS.withIndex().chunked(2).forEach { row ->
            Row {
                row.forEach { (i, name) ->
                    val (mark, color) = when {
                        i < failed -> "✓" to OkGreen
                        i == failed -> "✗" to BadRed
                        else -> "–" to GateMuted
                    }
                    Text("$mark $name", color = color, fontSize = 14.sp, modifier = Modifier.weight(1f),
                        fontWeight = if (i == failed) FontWeight.Black else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun AttackRow(a: AttackResult) {
    val color = if (a.pass) OkGreen else BadRed
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (a.pass) "✓" else "✗", color = color, fontWeight = FontWeight.Black)
        Column(Modifier.weight(1f)) {
            Text(a.name, fontSize = 14.sp, color = TextDark)
            Text((if (a.actual == VerifyCode.OK) "Cho qua" else "Từ chối: ${a.actual.message}") +
                if (a.pass) "" else " (mong đợi ${a.expected.name})", fontSize = 12.sp, color = color)
        }
        Text("${"%.2f".format(Locale.ROOT, a.elapsedMs)} ms", fontSize = 12.sp, color = GateMuted)
    }
}

@Composable
private fun AuditRow(e: AuditEntry) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Column(Modifier.weight(1f)) {
        Text("${e.seq}. ${e.action}", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextDark)
        if (e.detail.isNotEmpty()) Text(e.detail, fontSize = 12.sp, color = GateMuted)
    }
    Column(horizontalAlignment = Alignment.End) {
        Text(SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(e.at * 1000)), fontSize = 12.sp, color = GateMuted)
        Text(e.hash.take(12), fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = GateMuted)
    }
}

@Composable
private fun TamperRow(label: String, c: AuditCheck) = Text(
    if (c.brokenAt != null) "✓ $label: phát hiện ở dòng ${c.brokenAt}" else "✗ $label: KHÔNG phát hiện được",
    fontSize = 13.sp, color = if (c.brokenAt != null) OkGreen else BadRed)

@Composable
private fun LogRow(e: GateLogEntry) {
    val ok = e.code == VerifyCode.OK.name
    val reason = VerifyCode.entries.firstOrNull { it.name == e.code }?.message ?: e.code
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).background(if (ok) OkGreen else BadRed, CircleShape))
        Column(Modifier.weight(1f)) {
            Text(listOf(if (e.plate.isEmpty()) "" else "BS ${e.plate}", e.ticketCode).filter { it.isNotEmpty() }
                .joinToString(", ").ifEmpty { "Mã không xác thực được" }, fontSize = 14.sp, color = TextDark)
            Text(if (ok) (if (e.gate == Gate.ENTRY.name) "Xe đã vào" else "Xe đã ra") else reason,
                fontSize = 12.sp, color = if (ok) OkGreen else BadRed)
        }
        Text(SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(Date(e.at * 1000)), fontSize = 12.sp, color = GateMuted)
    }
}

@Composable
fun QrDialog(title: String, content: String, caption: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
        title = { Text(title, fontSize = 20.sp) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val bmp = remember(content) { qrBitmap(content, 800) }
                Image(bmp.asImageBitmap(), contentDescription = title, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
                Text(caption, fontSize = 13.sp, color = GateMuted)
            }
        }
    )
}

@Composable
fun PinDialog(request: PinRequest, state: GateUiState, viewModel: ParkingViewModel) {
    var pin by remember(request) { mutableStateOf("") }
    var again by remember(request) { mutableStateOf("") }
    val firstTime = !state.pinIsSet
    val ready = pin.length == ManagerPin.LENGTH && (!firstTime || pin == again) && !state.pinBusy

    @Composable
    fun pinField(value: String, label: String, onChange: (String) -> Unit) = OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it in '0'..'9' }.take(ManagerPin.LENGTH)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth()
    )

    AlertDialog(
        onDismissRequest = { if (!state.pinBusy) viewModel.cancelPin() },
        title = { Text(request.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (request.headline.isNotEmpty()) Text(request.headline, fontFamily = FontFamily.Monospace, fontSize = 20.sp,
                    fontWeight = FontWeight.Black)
                Text(request.note, fontSize = 14.sp)
                if (firstTime) Text("Chưa có PIN quản lý. Đặt PIN 6 chữ số, chỉ quản lý được biết.", fontSize = 13.sp)
                pinField(pin, if (firstTime) "PIN quản lý mới" else "PIN quản lý") { pin = it }
                if (firstTime) pinField(again, "Nhập lại PIN") { again = it }
                state.pinError?.let { Text(it, color = BadRed, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            TextButton(enabled = ready, onClick = { viewModel.confirmPin(pin); pin = "" }) {
                Text(request.confirm, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(enabled = !state.pinBusy, onClick = { viewModel.cancelPin() }) { Text("Huỷ") } }
    )
}

@Composable
private fun ResultPanel(r: VerifyResult?, gate: Gate, waiting: Boolean) {
    if (r == null) {
        Column(
            Modifier.fillMaxWidth().background(CardWhite, RoundedCornerShape(18.dp)).padding(horizontal = 18.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Sẵn sàng soát vé", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextDark)
            Text(if (gate == Gate.EXIT) "Quét vé lượt hoặc vé tháng khi xe ra" else "Quét vé tháng khi xe vào",
                fontSize = 14.sp, color = GateMuted)
        }
        return
    }
    val p = r.payload
    Column(
        Modifier.fillMaxWidth().background(if (r.ok) OkGreen else BadRed, RoundedCornerShape(18.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(when {
                !r.ok -> "TỪ CHỐI"
                waiting -> "VÉ HỢP LỆ"
                gate == Gate.ENTRY -> "XE ĐÃ VÀO"
                else -> "XE ĐÃ RA"
            },
            fontSize = 34.sp, fontWeight = FontWeight.Black, color = Color.White)
        if (!r.ok) Text(r.code.message, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
        if (r.detail.isNotEmpty()) Text(r.detail.replaceFirstChar { it.uppercase() }, fontSize = 14.sp, color = Color.White)
        if (p != null) {
            val plate = p.optString("bs")
            if (plate.isNotEmpty()) Text(
                plate, fontSize = if (plate.length <= 4) 52.sp else 34.sp, fontWeight = FontWeight.Black, color = TextDark,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(10.dp)).padding(vertical = 4.dp)
            )
            val vt = when (p.optString("vt")) { "XE" -> "Xe điện"; "XM" -> "Xe máy"; "XD" -> "Xe đạp"; else -> "" }
            Text(listOf(if (p.optString("k") == "T") "Vé tháng" else "Vé lượt", vt, p.optString("ma"), p.optString("nm"))
                .filter { it.isNotEmpty() }.joinToString(", "), fontSize = 15.sp, color = Color.White)
            if (waiting) Text("Đối chiếu biển số với xe rồi bấm xác nhận", fontSize = 14.sp,
                fontWeight = FontWeight.Bold, color = Color.White)
        }
        CheckSteps(r)
        Text("${r.code.name}, xác minh trong ${"%.2f".format(Locale.ROOT, r.elapsedMs)} ms", fontSize = 12.sp, color = Color.White)
    }
}

private fun qrBitmap(text: String, size: Int): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
    val pixels = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
}
