package com.example.givixi.ui

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.givixi.data.Ticket
import com.example.givixi.data.TicketRepository
import com.example.givixi.data.VehicleType
import kotlinx.coroutines.delay
import java.text.DecimalFormat

val DeepRed = Color(0xFFC62828)
val LightBg = Color(0xFFF1F5F9)
val CardWhite = Color(0xFFFFFFFF)
val TextDark = Color(0xFF0F172A)
val AmberGoldText = Color(0xFFFFD54F)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ParkingScreen(
    viewModel: ParkingViewModel,
    onRequestBluetoothPermission: () -> Unit
) {
    val uiState by viewModel.uiState.collectAsState()
    val gateState by viewModel.gateState.collectAsState()

    var showPrinterDialog by remember { mutableStateOf(false) }
    var showShiftDialog by remember { mutableStateOf(false) }
    var showPriceDialog by remember { mutableStateOf(false) }
    var sellTab by rememberSaveable { mutableStateOf(true) }

    var activeTopBannerMsg by remember { mutableStateOf<String?>(null) }

    val currencyFormat = DecimalFormat("#,###đ")

    LaunchedEffect(uiState.feedbackMessage) {
        uiState.feedbackMessage?.let { msg ->
            activeTopBannerMsg = msg
            viewModel.clearFeedbackMessage()
        }
    }

    LaunchedEffect(activeTopBannerMsg) {
        if (activeTopBannerMsg != null) { delay(2500); activeTopBannerMsg = null }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "GIVI - NHA CHUNG",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black,
                                color = Color.White
                            )
                            uiState.shiftSummary?.let { summary ->
                                Text(
                                    text = "Tổng: ${summary.totalTickets} vé | ${currencyFormat.format(summary.totalMoney)}",
                                    fontSize = 11.sp,
                                    color = AmberGoldText,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    },
                    actions = {

                        IconButton(
                            onClick = { showPriceDialog = true }
                        ) {
                            Text("⚙️", fontSize = 18.sp)
                        }

                        Button(
                            onClick = { showShiftDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB71C1C)),
                            modifier = Modifier.padding(end = 2.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text("📋 Bàn giao", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }

                        IconButton(
                            onClick = {
                                onRequestBluetoothPermission()
                                showPrinterDialog = true
                            }
                        ) {
                            Box {
                                Text("🖨️", fontSize = 20.sp)
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .align(Alignment.TopEnd)
                                        .background(
                                            color = if (uiState.isPrinterConnected) Color.Green else Color.Red,
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DeepRed,
                        titleContentColor = Color.White
                    )
                )

                Row(Modifier.fillMaxWidth().background(DeepRed)) {
                    HomeTab("Bán vé", sellTab, Modifier.weight(1f)) { sellTab = true }
                    HomeTab("Soát vé", !sellTab, Modifier.weight(1f)) { sellTab = false }
                }

                AnimatedVisibility(
                    visible = activeTopBannerMsg != null,
                    enter = slideInVertically(initialOffsetY = { -it }),
                    exit = slideOutVertically(targetOffsetY = { -it })
                ) {
                    activeTopBannerMsg?.let { msg ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF1E293B))
                                .padding(vertical = 8.dp, horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = msg,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        },
        containerColor = LightBg
    ) { innerPadding ->

        val configuration = LocalConfiguration.current
        val isLandscape = configuration.screenWidthDp > 600

        if (!sellTab) {
            GateScreen(viewModel, Modifier.padding(innerPadding))
        } else if (isLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(8.dp)
            ) {

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    SpeedEntrySection(
                        uiState = uiState,
                        onQuickElectric = viewModel::quickIssueElectricTicket,
                        onNumpadClick = viewModel::onNumpadClick,
                        onEnterClick = viewModel::onEnterClick,
                        onNumpadClear = viewModel::onNumpadClear
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    TicketFeedSection(
                        uiState = uiState,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onReprint = viewModel::reprintTicket,
                        onToggleCancelled = viewModel::toggleTicketCancelled
                    )
                }
            }
        } else {

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(6.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {

                Box(modifier = Modifier.weight(1f)) {
                    TicketFeedSection(
                        uiState = uiState,
                        onSearchQueryChange = viewModel::updateSearchQuery,
                        onReprint = viewModel::reprintTicket,
                        onToggleCancelled = viewModel::toggleTicketCancelled
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                SpeedEntrySection(
                    uiState = uiState,
                    onQuickElectric = viewModel::quickIssueElectricTicket,
                    onNumpadClick = viewModel::onNumpadClick,
                    onEnterClick = viewModel::onEnterClick,
                    onNumpadClear = viewModel::onNumpadClear
                )
            }
        }

        if (showPrinterDialog) {
            PrinterSettingsDialog(
                printerManager = viewModel.printerManager,
                isPrinterConnected = uiState.isPrinterConnected,
                connectedDeviceName = uiState.printerDeviceName,
                autoPrintEnabled = uiState.autoPrintEnabled,
                onToggleAutoPrint = viewModel::toggleAutoPrint,
                onConnectDevice = viewModel::connectPrinter,
                onDisconnect = viewModel.printerManager::disconnectPrinter,
                onDismiss = { showPrinterDialog = false }
            )
        }

        if (showShiftDialog && uiState.shiftSummary != null) {
            ShiftSummaryDialog(
                summary = uiState.shiftSummary!!,
                isPrinterConnected = uiState.isPrinterConnected,
                onPrintSummary = viewModel::printShiftSummary,
                onConfirmHandoverAndNextSession = viewModel::confirmHandoverAndNextSession,
                onDismiss = { showShiftDialog = false }
            )
        }

        gateState.pinRequest?.let { PinDialog(it, gateState, viewModel) }

        uiState.ticketImage?.let { TicketImageDialog(it, onDismiss = viewModel::closeTicketImage) }

        if (showPriceDialog) {
            PriceSettingsDialog(
                currentElectricPrice = uiState.electricPrice,
                currentMotorbikePrice = uiState.motorbikePrice,
                isEmailAutoSendEnabled = uiState.isEmailAutoSendEnabled,
                currentManagerEmail = uiState.managerEmail,
                onSave = viewModel::updateSettings,
                onDismiss = { showPriceDialog = false }
            )
        }
    }
}

@Composable
private fun HomeTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent, contentColor = Color.White, modifier = modifier) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Black else FontWeight.Normal,
                modifier = Modifier.padding(vertical = 10.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).background(if (selected) Color.White else Color.Transparent))
        }
    }
}

@Composable
fun SpeedEntrySection(
    uiState: ParkingUiState,
    onQuickElectric: () -> Unit,
    onNumpadClick: (String) -> Unit,
    onEnterClick: () -> Unit,
    onNumpadClear: () -> Unit
) {
    val currencyFormat = DecimalFormat("#,###đ")

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CardWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .background(Color(0xFFFEF3C7), shape = RoundedCornerShape(10.dp))
                        .border(2.dp, Color(0xFFD97706), RoundedCornerShape(10.dp))
                        .padding(vertical = 6.dp, horizontal = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "3 SỐ XE MÁY (${currencyFormat.format(uiState.motorbikePrice)}) • ${uiState.shiftSummary?.motorbikeCount ?: 0} vé",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFFB45309)
                        )

                        Spacer(modifier = Modifier.height(3.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (i in 0..2) {
                                val digit = uiState.licensePlateInput.getOrNull(i)?.toString() ?: ""
                                Box(
                                    modifier = Modifier
                                        .size(width = 44.dp, height = 42.dp)
                                        .background(Color.White, shape = RoundedCornerShape(6.dp))
                                        .border(
                                            width = 2.dp,
                                            color = if (digit.isNotEmpty()) Color(0xFFD97706) else Color(0xFFFCD34D),
                                            shape = RoundedCornerShape(6.dp)
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = digit,
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.Black,
                                        color = TextDark
                                    )
                                }
                            }
                        }
                    }
                }

                val eleBtnBg = if (uiState.isElectricConfirmationPending) Color(0xFFE65100) else Color(0xFF2E7D32)
                Button(
                    onClick = onQuickElectric,
                    colors = ButtonDefaults.buttonColors(containerColor = eleBtnBg),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(64.dp)
                        .weight(1.1f),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (uiState.isElectricConfirmationPending) {
                            Text("⚡ BẤM LẦN 2", fontWeight = FontWeight.Black, fontSize = 13.sp, color = Color.White)
                            Text("XÁC NHẬN?", fontSize = 11.sp, fontWeight = FontWeight.Black, color = AmberGoldText)
                        } else {
                            Text("⚡ XE ĐIỆN (${currencyFormat.format(uiState.electricPrice)})", fontWeight = FontWeight.Black, fontSize = 11.sp)
                            Text("• ${uiState.shiftSummary?.electricCount ?: 0} vé đã ghi", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = AmberGoldText)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            CustomSpeedNumpad(
                onNumpadClick = onNumpadClick,
                onEnterClick = onEnterClick,
                onNumpadClear = onNumpadClear
            )
        }
    }
}

@Composable
fun CustomSpeedNumpad(
    onNumpadClick: (String) -> Unit,
    onEnterClick: () -> Unit,
    onNumpadClear: () -> Unit
) {
    val buttons = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf("CLR", "0", "ENTER")
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        for (row in buttons) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                for (btn in row) {
                    val isAction = btn == "CLR" || btn == "ENTER"
                    val bgColor = when (btn) {
                        "CLR" -> Color(0xFFD32F2F)
                        "ENTER" -> Color(0xFF1565C0)
                        else -> Color(0xFFE2E8F0)
                    }
                    val textColor = if (isAction) Color.White else TextDark

                    Surface(
                        onClick = {
                            when (btn) {
                                "CLR" -> onNumpadClear()
                                "ENTER" -> onEnterClick()
                                else -> onNumpadClick(btn)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = bgColor,
                        shadowElevation = 1.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = if (btn == "ENTER") "ENTER ↵" else btn,
                                fontSize = if (isAction) 15.sp else 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = textColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TicketFeedSection(
    uiState: ParkingUiState,
    onSearchQueryChange: (String) -> Unit,
    onReprint: (Ticket) -> Unit,
    onToggleCancelled: (Ticket) -> Unit
) {
    val filteredTickets = uiState.todayTickets
    val listState = rememberLazyListState()

    val latestTicketId = filteredTickets.firstOrNull()?.id
    LaunchedEffect(latestTicketId) {
        if (latestTicketId != null) {
            listState.animateScrollToItem(0)
        }
    }

    Card(
        modifier = Modifier.fillMaxSize(),
        colors = CardDefaults.cardColors(containerColor = CardWhite),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(6.dp)) {
            if (filteredTickets.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Chưa có vé xe nào được ghi trong ngày", color = Color.Gray, fontSize = 13.sp)
                }
            } else {
                LazyColumn(
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(filteredTickets, key = { it.id }) { ticket ->
                        TicketItemCard(
                            ticket = ticket,
                            onReprint = { onReprint(ticket) },
                            onToggleCancelled = { onToggleCancelled(ticket) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TicketItemCard(
    ticket: Ticket,
    onReprint: () -> Unit,
    onToggleCancelled: () -> Unit
) {
    val isElectric = ticket.vehicleType == VehicleType.ELECTRIC
    val currencyFormat = DecimalFormat("#,###đ")

    val cardBg = if (ticket.isCancelled) Color(0xFFFFEBEE) else Color(0xFFF8FAFC)
    val badgeBg = if (ticket.isCancelled) Color(0xFFD32F2F) else if (isElectric) Color(0xFF1565C0) else Color(0xFFE65100)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(8.dp)),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {

                    Box(
                        modifier = Modifier
                            .background(badgeBg, shape = RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = ticket.ticketCode,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.sp,
                            color = Color.White
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    if (ticket.vehicleType == VehicleType.MOTORBIKE && !ticket.licensePlateLast3.isNullOrBlank()) {
                        Text(
                            text = "BS: ${ticket.licensePlateLast3}",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            color = TextDark,
                            textDecoration = if (ticket.isCancelled) TextDecoration.LineThrough else TextDecoration.None
                        )
                    } else {
                        Text(
                            text = "Xe điện",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = Color.Gray,
                            textDecoration = if (ticket.isCancelled) TextDecoration.LineThrough else TextDecoration.None
                        )
                    }

                    if (ticket.isCancelled) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "[ VÉ LỖI ]",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Black,
                            color = Color(0xFFD32F2F)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = TicketRepository.formatTimestamp(ticket.timestamp),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (ticket.isCancelled) "0đ" else currencyFormat.format(ticket.price),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (ticket.isCancelled) Color.Gray else DeepRed
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onReprint, modifier = Modifier.size(36.dp)) {
                    Text("🖨️", fontSize = 16.sp)
                }

                if (ticket.isCancelled) {

                    Button(
                        onClick = onToggleCancelled,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("Khôi phục ↺", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                } else {

                    Button(
                        onClick = onToggleCancelled,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text("Vé lỗi 🚫", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun TicketImageDialog(image: TicketImageState, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(image.bitmap.asImageBitmap(), contentDescription = "Vé ${image.ticketCode}",
                    contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().weight(1f, fill = false))
                Text(if (image.uri != null) "Đã lưu ảnh vào thư mục GIVI" else "Không lưu được ảnh vé", fontSize = 13.sp,
                    color = if (image.uri != null) Color(0xFF5B6472) else DeepRed, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
        dismissButton = {
            image.uri?.let { uri ->
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    context.startActivity(Intent.createChooser(send, "Gửi vé ${image.ticketCode}"))
                }) { Text("Gửi cho khách") }
            }
        }
    )
}
