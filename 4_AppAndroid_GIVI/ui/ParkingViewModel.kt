package com.example.givixi.ui

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.givixi.data.CsvExportManager
import com.example.givixi.data.EmailSettingsRepository
import com.example.givixi.data.PriceSettingsRepository
import com.example.givixi.data.ShiftSummary
import com.example.givixi.data.Ticket
import com.example.givixi.data.TicketRepository
import com.example.givixi.data.VehicleType
import com.example.givixi.printer.ThermalPrinterManager
import com.example.givixi.printer.TicketImage
import com.example.givixi.security.AuditChain
import com.example.givixi.security.AuditCheck
import com.example.givixi.security.AuditEntry
import com.example.givixi.security.AuditLog
import com.example.givixi.security.Crl
import com.example.givixi.security.Ecdsa
import com.example.givixi.security.Gate
import com.example.givixi.security.GateDbHelper
import com.example.givixi.security.GateLogEntry
import com.example.givixi.security.ManagerPin
import com.example.givixi.security.PinResult
import com.example.givixi.security.PrefsPinStore
import com.example.givixi.security.QrCodec
import com.example.givixi.security.TicketQr
import com.example.givixi.security.Attendance
import com.example.givixi.security.AttackResult
import com.example.givixi.security.SecurityDemo
import com.example.givixi.security.TicketVerifier
import com.example.givixi.security.VerifyCode
import com.example.givixi.security.VerifyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TicketImageState(val ticketCode: String, val bitmap: Bitmap, val uri: Uri?)

data class ParkingUiState(
    val selectedVehicleType: VehicleType = VehicleType.MOTORBIKE,
    val licensePlateInput: String = "",
    val todayTickets: List<Ticket> = emptyList(),
    val shiftSummary: ShiftSummary? = null,
    val electricPrice: Int = PriceSettingsRepository.DEFAULT_ELECTRIC_PRICE,
    val motorbikePrice: Int = PriceSettingsRepository.DEFAULT_MOTORBIKE_PRICE,
    val isEmailAutoSendEnabled: Boolean = EmailSettingsRepository.DEFAULT_AUTO_SEND,
    val managerEmail: String = EmailSettingsRepository.DEFAULT_MANAGER_EMAIL,
    val isElectricConfirmationPending: Boolean = false,
    val autoPrintEnabled: Boolean = true,
    val isPrinterConnected: Boolean = false,
    val printerDeviceName: String? = null,
    val lastCreatedTicket: Ticket? = null,
    val feedbackMessage: String? = null,
    val searchQuery: String = "",
    val ticketImage: TicketImageState? = null
)

class PinRequest(val title: String, val headline: String, val note: String, val confirm: String, val action: () -> Unit)

data class AuditReport(val real: AuditCheck, val target: Long, val edited: AuditCheck?, val deleted: AuditCheck?)

data class PendingPass(val qr: String, val gate: Gate, val scannedAt: Long, val label: String)

data class GateUiState(
    val gate: Gate = Gate.EXIT,
    val lastResult: VerifyResult? = null,
    val pendingPass: PendingPass? = null,
    val log: List<GateLogEntry> = emptyList(),
    val ownKid: String = "",
    val ownKeyQr: String = "",
    val trustedKeys: List<Pair<String, String>> = emptyList(),
    val crlVersions: Map<String, Long> = emptyMap(),
    val pinRequest: PinRequest? = null,
    val pinIsSet: Boolean = false,
    val pinError: String? = null,
    val pinBusy: Boolean = false,
    val message: String? = null,
    val attendance: List<Attendance> = emptyList(),
    val attacks: List<AttackResult> = emptyList(),
    val attacksRunning: Boolean = false,
    val audit: List<AuditEntry> = emptyList(),
    val auditReport: AuditReport? = null
)

class ParkingViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = TicketRepository(application)
    val printerManager = ThermalPrinterManager(application)

    private val _uiState = MutableStateFlow(ParkingUiState())
    val uiState: StateFlow<ParkingUiState> = _uiState.asStateFlow()

    private var electricTimerJob: Job? = null

    private val gateDb = GateDbHelper(application) { tid -> repository.isQrTidCancelled(tid) }
    private val managerPin = ManagerPin(PrefsPinStore(application))
    private val auditLog = AuditLog(application, repository.signer)
    private val _gateState = MutableStateFlow(GateUiState())
    val gateState: StateFlow<GateUiState> = _gateState.asStateFlow()

    init {
        loadTodayData()

        gateDb.addTrustedKey(repository.signer.publicKeyDer, "Máy này (Keystore)")
        refreshGate()
    }

    private fun refreshGate(message: String? = null) {
        _gateState.value = _gateState.value.copy(
            log = gateDb.recentLog(),
            attendance = gateDb.attendance(startOfToday()),
            ownKid = repository.signer.kid,
            ownKeyQr = TicketQr.publicKeyQr(repository.signer),
            trustedKeys = gateDb.trustedKeyLabels(),
            crlVersions = gateDb.crlVersions(),
            pinIsSet = managerPin.isSet,
            audit = auditLog.recent(),
            message = message
        )
    }

    fun setGate(gate: Gate) {
        val warning = unconfirmedWarning()
        _gateState.value = _gateState.value.copy(gate = gate, lastResult = null, pendingPass = null)
        refreshGate(warning)
    }

    private fun clean(raw: String) = raw.filterNot { it.isWhitespace() }

    private fun startOfToday(): Long = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis / 1000

    private fun vehicleLabel(r: VerifyResult): String {
        val p = r.payload ?: return ""
        return listOf(p.optString("ma").ifEmpty { p.optString("nm") }, p.optString("bs").let { if (it.isEmpty()) "" else "BS $it" })
            .filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun unconfirmedWarning(nextQr: String? = null): String? {
        val p = _gateState.value.pendingPass ?: return null
        if (p.qr == nextQr) return null
        auditLog.add("Chưa xác nhận", "${p.gate.label}, ${p.label}")
        return "Chưa bấm xác nhận cho xe ${p.label}. Vé đó vẫn còn dùng được."
    }

    fun confirmPass() {
        val p = _gateState.value.pendingPass ?: return

        if (System.currentTimeMillis() / 1000 - p.scannedAt !in 0..CONFIRM_SECONDS) {
            auditLog.add("Quá giờ xác nhận", "${p.gate.label}, ${p.label}")
            _gateState.value = _gateState.value.copy(lastResult = null, pendingPass = null)
            return refreshGate("Quá thời gian xác nhận xe ${p.label}. Hãy quét lại vé.")
        }

        val result = TicketVerifier(gateDb.trustedKeys(), gateDb).verify(p.qr, p.gate, p.scannedAt)
        if (!result.ok) gateDb.logRejected(p.gate, result.code, result.payload)
        auditLog.add(if (!result.ok) "Từ chối" else if (p.gate == Gate.ENTRY) "Xe đã vào" else "Xe đã ra",
            p.label + if (result.ok) "" else ", ${result.code.name}")
        _gateState.value = _gateState.value.copy(lastResult = result, pendingPass = null)
        refreshGate()
    }

    fun cancelPass() {
        val p = _gateState.value.pendingPass ?: return
        auditLog.add("Huỷ lượt", "${p.gate.label}, ${p.label}")
        _gateState.value = _gateState.value.copy(lastResult = null, pendingPass = null)
        refreshGate("Đã huỷ, xe ${p.label} không được ghi lượt.")
    }

    fun runAttacks() {
        if (_gateState.value.attacksRunning) return
        _gateState.value = _gateState.value.copy(attacksRunning = true)
        viewModelScope.launch {
            val results = withContext(Dispatchers.Default) { SecurityDemo.run(repository.signer) }
            _gateState.value = _gateState.value.copy(attacks = results, attacksRunning = false)
        }
    }

    fun onScanned(raw: String) {
        val text = clean(raw)
        when {
            text.startsWith(QrCodec.KEY_PREFIX) -> {
                unconfirmedWarning()
                auditLog.add("Từ chối", "QR khoá đưa vào chỗ quét vé")
                _gateState.value = _gateState.value.copy(lastResult = null, pendingPass = null)
                refreshGate("Đây là QR khoá, không phải vé. Khoá chỉ thêm được ở mục \"Quét khoá / CRL\" với PIN quản lý.")
            }
            text.startsWith(QrCodec.CRL_PREFIX) -> importCrl(text)
            else -> {
                val gate = _gateState.value.gate
                val now = System.currentTimeMillis() / 1000
                val warning = unconfirmedWarning(text)

                val result = TicketVerifier(gateDb.trustedKeys(), gateDb).verify(text, gate, now, commit = false)
                if (result.code != VerifyCode.OK) gateDb.logRejected(gate, result.code, result.payload)

                auditLog.add(if (result.ok) "Quét hợp lệ" else "Từ chối",
                    listOf(gate.label, vehicleLabel(result), if (result.ok) "" else result.code.name).filter { it.isNotEmpty() }.joinToString(", "))
                _gateState.value = _gateState.value.copy(
                    lastResult = result,
                    pendingPass = if (result.ok) PendingPass(text, gate, now, vehicleLabel(result)) else null
                )
                refreshGate(warning)
            }
        }
    }

    fun onKeyOrCrlScanned(raw: String) {
        val text = clean(raw)
        unconfirmedWarning()
        _gateState.value = _gateState.value.copy(lastResult = null, pendingPass = null)
        when {
            text.startsWith(QrCodec.KEY_PREFIX) -> {
                val der = try {
                    QrCodec.b64d(text.removePrefix(QrCodec.KEY_PREFIX)).also { Ecdsa.publicFromDer(it) }
                } catch (e: Exception) {
                    refreshGate("QR khoá không hợp lệ")
                    return
                }
                val kid = QrCodec.keyId(der)
                if (kid in gateDb.trustedKeys()) refreshGate("Khoá $kid đã được tin cậy từ trước")
                else _gateState.value = _gateState.value.copy(pinError = null, pinRequest = PinRequest(
                    title = "Tin cậy khoá mới?", headline = kid.chunked(4).joinToString(" "),
                    note = "Đối chiếu mã trên với mã khoá (kid) hiện ở trang quản trị hoặc máy phát hành. " +
                        "Khác một ký tự là khoá giả: bấm Huỷ. Mọi vé ký bằng khoá này sẽ được cho qua.",
                    confirm = "Tin cậy"
                ) {
                    gateDb.addTrustedKey(der, "Nhập bằng QR")
                    auditLog.add("Thêm khoá tin cậy", kid)
                    refreshGate("Đã thêm khoá tin cậy $kid")
                })
            }
            text.startsWith(QrCodec.CRL_PREFIX) -> importCrl(text)
            else -> refreshGate("Đây không phải QR khoá hoặc CRL")
        }
    }

    private fun importCrl(text: String) {
        val crl = Crl.parseAndVerify(text, gateDb.trustedKeys())
        val message = when {
            crl == null -> "CRL bị từ chối: chữ ký sai hoặc khoá không tin cậy"
            gateDb.saveCrlIfNewer(crl) -> "Đã cập nhật CRL v${crl.version} (${crl.revoked.size} vé thu hồi)"
            else -> "CRL v${crl.version} không mới hơn bản đang có - bỏ qua"
        }
        auditLog.add("Danh sách thu hồi", message)
        refreshGate(message)
    }

    fun requestRemoveKey(kid: String) {
        if (kid == repository.signer.kid) return
        requestPin(PinRequest("Xoá khoá tin cậy?", kid.chunked(4).joinToString(" "), "Vé ký bằng khoá này sẽ bị từ chối.", "Xoá") {
            gateDb.removeTrustedKey(kid)
            auditLog.add("Xoá khoá tin cậy", kid)
            refreshGate("Đã xoá khoá $kid")
        })
    }

    private fun requestPin(request: PinRequest) {
        _gateState.value = _gateState.value.copy(pinRequest = request, pinError = null)
    }

    fun cancelPin() {
        _gateState.value = _gateState.value.copy(pinRequest = null, pinError = null)
    }

    fun confirmPin(pin: String) {
        val request = _gateState.value.pinRequest ?: return
        if (_gateState.value.pinBusy) return
        _gateState.value = _gateState.value.copy(pinBusy = true, pinError = null)
        viewModelScope.launch {
            val firstTime = !managerPin.isSet
            val error = withContext(Dispatchers.Default) {
                if (firstTime) {
                    if (managerPin.create(pin)) null else "PIN phải gồm ${ManagerPin.LENGTH} chữ số"
                } else when (val r = managerPin.check(pin)) {
                    is PinResult.Ok -> null
                    is PinResult.Wrong -> "Sai PIN, còn ${r.triesLeft} lần thử"
                    is PinResult.Locked -> "Nhập sai quá nhiều lần. Thử lại sau ${(r.seconds + 59) / 60} phút"
                }
            }
            if (error != null) {
                if (!firstTime) auditLog.add("Sai PIN quản lý", "${request.title} ${request.headline}")
                _gateState.value = _gateState.value.copy(pinBusy = false, pinError = error)
                return@launch
            }
            if (firstTime) auditLog.add("Đặt PIN quản lý", "")
            _gateState.value = _gateState.value.copy(pinBusy = false, pinRequest = null)
            request.action()
            refreshGate(_gateState.value.message)
        }
    }

    fun checkAudit() {
        viewModelScope.launch {
            val report = withContext(Dispatchers.Default) {
                val all = auditLog.all()
                val key = Ecdsa.publicFromDer(repository.signer.publicKeyDer)
                val i = (all.size - 1) / 2
                val canTry = all.size >= 2
                AuditReport(
                    real = AuditChain.check(all, key),
                    target = i + 1L,
                    edited = if (canTry) AuditChain.check(all.mapIndexed { k, e -> if (k == i) e.copy(detail = e.detail + "*") else e }, key) else null,
                    deleted = if (canTry) AuditChain.check(all.filterIndexed { k, _ -> k != i }, key) else null
                )
            }
            _gateState.value = _gateState.value.copy(auditReport = report)
            refreshGate()
        }
    }

    fun runDeviceBenchmark(n: Int) {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val report = com.example.givixi.security.DeviceBenchmark.run(repository.signer, n)
            report.lines().forEach { android.util.Log.i("GateBench", it) }
        }
    }

    fun clearGateMessage() {
        _gateState.value = _gateState.value.copy(message = null)
    }

    fun loadTodayData() {
        val tickets = repository.getTodayActiveSessionTickets()
        val summary = repository.getTodayShiftSummary()
        val elePrice = repository.priceSettingsRepo.getElectricPrice()
        val mbPrice = repository.priceSettingsRepo.getMotorbikePrice()
        val isEmailAuto = repository.emailSettingsRepo.isAutoSendEnabled()
        val email = repository.emailSettingsRepo.getManagerEmail()

        _uiState.value = _uiState.value.copy(
            todayTickets = tickets,
            shiftSummary = summary,
            electricPrice = elePrice,
            motorbikePrice = mbPrice,
            isEmailAutoSendEnabled = isEmailAuto,
            managerEmail = email,
            isPrinterConnected = printerManager.isConnected(),
            printerDeviceName = printerManager.getConnectedDeviceName()
        )
    }

    fun onNumpadClick(digit: String) {
        val currentState = _uiState.value
        val currentInput = currentState.licensePlateInput

        if (currentInput.length < 3) {
            val newInput = currentInput + digit
            _uiState.value = currentState.copy(
                selectedVehicleType = VehicleType.MOTORBIKE,
                licensePlateInput = newInput
            )
        }
    }

    fun onEnterClick() {
        val currentInput = _uiState.value.licensePlateInput.trim()
        if (currentInput.isNotEmpty()) {
            issueMotorbikeTicket(currentInput)
        } else {
            _uiState.value = _uiState.value.copy(
                feedbackMessage = "Vui lòng nhập số xe máy trước khi bấm ENTER!"
            )
        }
    }

    fun onNumpadBackspace() {
        val current = _uiState.value.licensePlateInput
        if (current.isNotEmpty()) {
            _uiState.value = _uiState.value.copy(
                licensePlateInput = current.dropLast(1)
            )
        }
    }

    fun onNumpadClear() {
        _uiState.value = _uiState.value.copy(licensePlateInput = "")
    }

    fun updateSearchQuery(query: String) {
        _uiState.value = _uiState.value.copy(searchQuery = query)
    }

    fun updateSettings(electricPrice: Int, motorbikePrice: Int, autoSendEnabled: Boolean, email: String) {
        val now = _uiState.value
        val changes = buildList {
            if (electricPrice != now.electricPrice) add("Xe điện ${now.electricPrice}đ thành ${electricPrice}đ")
            if (motorbikePrice != now.motorbikePrice) add("Xe máy ${now.motorbikePrice}đ thành ${motorbikePrice}đ")
            if (autoSendEnabled != now.isEmailAutoSendEnabled) add(if (autoSendEnabled) "Bật gửi email" else "Tắt gửi email")
            if (email != now.managerEmail) add("Đổi email nhận báo cáo")
        }
        if (changes.isEmpty()) return
        requestPin(PinRequest("Đổi cài đặt?", "", changes.joinToString("\n"), "Lưu") {
            repository.priceSettingsRepo.savePrices(electricPrice, motorbikePrice)
            repository.emailSettingsRepo.saveEmailSettings(autoSendEnabled, email)
            auditLog.add("Đổi cài đặt", changes.joinToString("; "))
            loadTodayData()
            _uiState.value = _uiState.value.copy(feedbackMessage = "Đã lưu cài đặt mới!")
        })
    }

    fun quickIssueElectricTicket() {
        if (!_uiState.value.isElectricConfirmationPending) {

            _uiState.value = _uiState.value.copy(
                isElectricConfirmationPending = true,
                feedbackMessage = "Bấm thêm 1 lần nữa để XÁC NHẬN vé Xe Điện!"
            )
            electricTimerJob?.cancel()
            electricTimerJob = viewModelScope.launch {
                delay(2500)
                _uiState.value = _uiState.value.copy(isElectricConfirmationPending = false)
            }
        } else {

            electricTimerJob?.cancel()
            _uiState.value = _uiState.value.copy(isElectricConfirmationPending = false)
            viewModelScope.launch {
                val ticket = repository.createAndSaveTicket(VehicleType.ELECTRIC)
                onTicketCreatedSuccess(ticket, "Đã ghi vé Xe Điện [${ticket.ticketCode}]")
            }
        }
    }

    fun issueMotorbikeTicket(plateLast3: String) {
        viewModelScope.launch {
            val ticket = repository.createAndSaveTicket(VehicleType.MOTORBIKE, plateLast3)
            _uiState.value = _uiState.value.copy(licensePlateInput = "")
            onTicketCreatedSuccess(ticket, "Đã ghi vé Xe Máy [${ticket.ticketCode}] - BS: $plateLast3")
        }
    }

    private fun onTicketCreatedSuccess(ticket: Ticket, message: String) {
        auditLog.add("Bán vé", "${ticketLabel(ticket)}, ${ticket.price}đ")
        _uiState.value = _uiState.value.copy(
            lastCreatedTicket = ticket,
            feedbackMessage = message
        )
        loadTodayData()
        refreshGate(_gateState.value.message)

        if (_uiState.value.autoPrintEnabled && printerManager.isConnected()) {
            viewModelScope.launch {
                printerManager.printTicket(ticket)
            }
        }

        makeTicketImage(ticket, show = !printerManager.isConnected())
    }

    private fun makeTicketImage(ticket: Ticket, show: Boolean) {
        viewModelScope.launch {
            val image = withContext(Dispatchers.IO) {
                val bitmap = TicketImage.render(ticket)
                val uri = try {
                    TicketImage.save(getApplication(), ticket, bitmap)
                } catch (e: Exception) {
                    android.util.Log.e("TicketImage", "Lưu ảnh vé thất bại", e)
                    null
                }
                TicketImageState(ticket.ticketCode, bitmap, uri)
            }
            if (show) _uiState.value = _uiState.value.copy(ticketImage = image)
            else if (image.uri == null) _uiState.value = _uiState.value.copy(feedbackMessage = "Không lưu được ảnh vé ${ticket.ticketCode}")
        }
    }

    fun closeTicketImage() {
        _uiState.value = _uiState.value.copy(ticketImage = null)
    }

    fun reprintTicket(ticket: Ticket) {
        makeTicketImage(ticket, show = true)
        viewModelScope.launch {
            if (printerManager.isConnected()) {
                val success = printerManager.printTicket(ticket)
                _uiState.value = _uiState.value.copy(
                    feedbackMessage = if (success) "Đã in lại vé ${ticket.ticketCode}" else "Lỗi khi in lại vé"
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    feedbackMessage = "Máy in chưa kết nối!"
                )
            }
        }
    }

    private fun ticketLabel(t: Ticket) =
        t.ticketCode + (t.licensePlateLast3?.takeIf { it.isNotBlank() }?.let { " BS $it" } ?: "")

    fun toggleTicketCancelled(ticket: Ticket) {
        val voiding = !ticket.isCancelled
        requestPin(PinRequest(
            title = if (voiding) "Báo vé lỗi?" else "Khôi phục vé?",
            headline = ticketLabel(ticket),
            note = if (voiding) "Trừ ${ticket.price}đ khỏi ca và vé này không dùng để lấy xe được nữa."
                else "Cộng lại ${ticket.price}đ vào ca và vé dùng được như bình thường.",
            confirm = if (voiding) "Báo lỗi" else "Khôi phục"
        ) {
            repository.toggleTicketCancelled(ticket)
            auditLog.add(if (voiding) "Báo vé lỗi" else "Khôi phục vé", "${ticketLabel(ticket)}, ${ticket.price}đ")
            loadTodayData()
            val msg = if (voiding) "Đã chuyển vé ${ticket.ticketCode} thành VÉ LỖI" else "Đã khôi phục vé ${ticket.ticketCode} hợp lệ"
            _uiState.value = _uiState.value.copy(feedbackMessage = msg)
        })
    }

    fun confirmHandoverAndNextSession() {
        viewModelScope.launch {
            val dateStr = TicketRepository.getCurrentDateStr()
            val currentTickets = _uiState.value.todayTickets
            val activeSessionNum = _uiState.value.shiftSummary?.currentSessionNumber ?: 1

            val summary = repository.getTodayShiftSummary()
            val handover = auditLog.add("Bàn giao ca",
                "$dateStr đợt $activeSessionNum, ${summary.totalTickets} vé, ${summary.totalMoney}đ, ${summary.cancelledCount} vé lỗi")

            if (printerManager.isConnected()) {
                printerManager.printShiftSummary(summary, handover.code)
            }

            val csvFile = CsvExportManager.generateShiftCsvFile(
                context = getApplication(),
                dateStr = dateStr,
                sessionNumber = activeSessionNum,
                tickets = currentTickets,
                auditCode = handover.code
            )

            repository.completeShiftSession()
            loadTodayData()
            refreshGate()

            _uiState.value = _uiState.value.copy(
                feedbackMessage = "Đã bàn giao Đợt $activeSessionNum. Mã nhật ký ${handover.code}"
            )

            if (_uiState.value.isEmailAutoSendEnabled) {
                CsvExportManager.sendCsvViaEmailIntent(
                    context = getApplication(),
                    managerEmail = _uiState.value.managerEmail,
                    sessionNumber = activeSessionNum,
                    dateStr = dateStr,
                    csvFile = csvFile
                )
            }
        }
    }

    fun toggleAutoPrint(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(autoPrintEnabled = enabled)
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun connectPrinter(device: BluetoothDevice) {
        viewModelScope.launch {
            val success = printerManager.connectPrinter(device)
            _uiState.value = _uiState.value.copy(
                isPrinterConnected = success,
                printerDeviceName = if (success) printerManager.getConnectedDeviceName() else null,
                feedbackMessage = if (success) "Đã kết nối máy in ${device.name ?: device.address}" else "Kết nối máy in thất bại!"
            )
        }
    }

    fun printShiftSummary() {
        viewModelScope.launch {
            val summary = repository.getTodayShiftSummary()
            if (printerManager.isConnected()) {
                val success = printerManager.printShiftSummary(summary)
                _uiState.value = _uiState.value.copy(
                    feedbackMessage = if (success) "Đã in phiếu bàn giao ca!" else "Lỗi khi in phiếu bàn giao ca"
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    feedbackMessage = "Máy in chưa kết nối!"
                )
            }
        }
    }

    fun clearFeedbackMessage() {
        _uiState.value = _uiState.value.copy(feedbackMessage = null)
    }
}

private const val CONFIRM_SECONDS = 120L
