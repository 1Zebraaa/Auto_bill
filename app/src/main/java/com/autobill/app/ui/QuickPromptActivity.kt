package com.autobill.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.room.withTransaction
import com.autobill.app.AutoBillApp
import com.autobill.app.data.BillDirection
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.TimeSource
import com.autobill.app.data.formatYuan
import com.autobill.app.notification.BillAlertNotifier
import com.autobill.app.ocr.BitmapTileOcrEngine
import com.autobill.app.ocr.OcrImportKind
import com.autobill.app.ocr.ParsedReceipt
import com.autobill.app.ocr.ReceiptOcrParser
import com.autobill.app.ui.components.ChannelMark
import com.autobill.app.ui.components.Choices
import com.autobill.app.ui.components.CungenAmountText
import com.autobill.app.ui.components.Hint
import com.autobill.app.ui.components.PaperCard
import com.autobill.app.ui.theme.CungenTheme
import com.autobill.app.ui.theme.tone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class QuickPromptActivity : ComponentActivity() {
    private val container get() = (application as AutoBillApp).container
    private var recordId by mutableLongStateOf(0L)
    private var submittingId: Long? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(SystemBarStyle.dark(clear), SystemBarStyle.dark(clear))
        recordId = intent.getLongExtra(BillAlertNotifier.EXTRA_OPEN_RECORD_ID, 0L)
        setContent {
            var bill by remember { mutableStateOf<BillRecordEntity?>(null) }
            LaunchedEffect(recordId) {
                val id = recordId
                container.repository.observeById(id).collect {
                    if (id != recordId || id == submittingId) return@collect
                    if (it?.statusEnum != BillStatus.PENDING) finish()
                    else bill = it
                }
            }
            val recent by remember {
                container.repository.records.map { records ->
                    records.asSequence().filter { it.purpose.isNotBlank() }
                        .sortedByDescending { it.updatedAtMillis }
                        .map { it.purpose.trim() }.distinct().take(4).toList()
                }.flowOn(Dispatchers.Default)
            }.collectAsStateWithLifecycle(initialValue = emptyList())
            CungenTheme {
                bill?.let { record ->
                    QuickPromptSheet(
                        record, recent, onDismiss = { finish() },
                        onIgnore = { complete(record.id, null) },
                        onSave = { complete(record.id, it) }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        recordId = intent.getLongExtra(BillAlertNotifier.EXTRA_OPEN_RECORD_ID, 0L)
    }

    private fun complete(id: Long, submission: QuickPromptSubmission?) {
        if (id != recordId || id == submittingId) return
        submittingId = id
        lifecycleScope.launch {
            if (submission == null) container.repository.markIgnored(id)
            else if (submission.receipt == null) {
                container.repository.applyQuickReplyPurpose(id, submission.purpose)
            } else {
                container.database.withTransaction {
                    val bill = container.repository.getById(id) ?: return@withTransaction
                    val receipt = submission.receipt
                    val amount = if (submission.useScreenshot) {
                        requireNotNull(receipt.amountCents)
                    } else bill.amountCents
                    val merchant = if (bill.merchant.isBlank() || submission.adoptMerchant) {
                        receipt.merchant.trim().ifEmpty { bill.merchant }
                    } else bill.merchant
                    container.repository.update(bill.copy(
                        amountCents = amount,
                        merchant = merchant,
                        purpose = submission.purpose.trim(),
                        status = BillStatus.COMPLETED.name,
                        txnTimeMillis = receipt.txnTimeMillis ?: bill.txnTimeMillis,
                        timeSource = if (receipt.txnTimeMillis == null) bill.timeSource
                            else TimeSource.TRANSACTION_ACTUAL.name,
                        importedMillis = System.currentTimeMillis(),
                        platformTxnId = bill.platformTxnId ?: receipt.platformTxnId?.trim()?.ifEmpty { null },
                        ocrAmountCents = receipt.amountCents.takeIf { it == amount },
                        ocrConflictNote = null,
                        sourceFlags = (bill.sourceFlags.split(',') + "OCR")
                            .filter { it.isNotEmpty() }.distinct().joinToString(","),
                        updatedAtMillis = System.currentTimeMillis()
                    ))
                }
            }
            container.alertNotifier.cancelCaptureAlert(id)
            if (id == recordId) finish()
        }
    }

    companion object {
        fun createIntent(context: Context, recordId: Long): Intent =
            Intent(context, QuickPromptActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(BillAlertNotifier.EXTRA_OPEN_RECORD_ID, recordId)
            }
    }
}

private data class QuickPromptSubmission(
    val purpose: String,
    val receipt: ParsedReceipt? = null,
    val useScreenshot: Boolean = false,
    val adoptMerchant: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickPromptSheet(
    bill: BillRecordEntity, recent: List<String>, onDismiss: () -> Unit,
    onIgnore: () -> Unit, onSave: (QuickPromptSubmission) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.surfaceVariant,
        scrimColor = Color.Black.copy(alpha = 0.32f),
        dragHandle = {
            Spacer(Modifier.padding(vertical = 12.dp).size(36.dp, 4.dp).background(colors.outline, CircleShape))
        }
    ) {
        key(bill.id) {
            var purpose by rememberSaveable { mutableStateOf(bill.purpose) }
            var receipt by remember { mutableStateOf<ParsedReceipt?>(null) }
            var recognizing by rememberSaveable { mutableStateOf(false) }
            var ocrError by rememberSaveable { mutableStateOf<String?>(null) }
            var purposePrefilled by rememberSaveable { mutableStateOf(false) }
            var useScreenshot by rememberSaveable { mutableStateOf(false) }
            var adoptMerchant by rememberSaveable { mutableStateOf(false) }
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val focus = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null && !recognizing) {
                    keyboard?.hide()
                    scope.launch {
                        recognizing = true
                        ocrError = null
                        receipt = null
                        useScreenshot = false
                        adoptMerchant = false
                        try {
                            val lines = BitmapTileOcrEngine.recognizeLines(context, uri)
                            if (lines.isEmpty()) {
                                ocrError = "未识别到文字，请选择清晰、完整的单笔账单截图。"
                            } else {
                                val parsed = withContext(Dispatchers.Default) { ReceiptOcrParser.parse(lines) }
                                when (parsed.kind) {
                                    OcrImportKind.SUMMARY_ONLY ->
                                        ocrError = "这张截图是汇总日报，请改选单笔账单详情截图。"
                                    OcrImportKind.UNKNOWN ->
                                        ocrError = "未能确认单笔交易，请改选包含金额、时间或单号的详情截图。"
                                    OcrImportKind.SINGLE_RECEIPT -> {
                                        receipt = parsed
                                        val suggestion = parsed.itemSummary.ifBlank {
                                            parsed.suggestedNotes.firstOrNull().orEmpty()
                                        }
                                        if (purpose.isBlank() && suggestion.isNotBlank()) {
                                            purpose = suggestion
                                            purposePrefilled = true
                                        }
                                    }
                                }
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            ocrError = "截图读取或识别失败，请重新选图。"
                        } finally {
                            recognizing = false
                        }
                    }
                }
            }
            fun save(value: String) {
                onSave(QuickPromptSubmission(value, receipt, useScreenshot, adoptMerchant))
            }
            LaunchedEffect(bill.id) {
                delay(180)
                focus.requestFocus()
                keyboard?.show()
            }
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PromptTicket(bill)
                if (recognizing) {
                    Hint("正在本机离线识图…")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                ocrError?.let { Text(it, color = colors.error, fontSize = 13.sp) }
                receipt?.let { parsed ->
                    PaperCard {
                        Text("OCR 已识别", fontWeight = FontWeight.Bold)
                        Text("商户 · ${parsed.merchant.ifBlank { "未识别" }}", fontSize = 13.sp)
                        Hint("时间 · ${parsed.txnTimeMillis?.stamp() ?: "未识别"} · 单号 · ${if (parsed.platformTxnId.isNullOrBlank()) "未识别" else "已识别"}")
                        if (bill.merchant.isNotBlank() && parsed.merchant.isNotBlank() && parsed.merchant != bill.merchant) {
                            TextButton(onClick = { adoptMerchant = !adoptMerchant }) {
                                Text(if (adoptMerchant) "保存时采用截图商户 ✓" else "采用截图商户")
                            }
                        }
                        if (parsed.amountCents != null && parsed.amountCents != bill.amountCents) {
                            Hint("截图金额与原单不同，请选择")
                            Choices(listOf(false, true), useScreenshot, {
                                if (it) "采用截图金额 ¥${formatYuan(parsed.amountCents)}"
                                else "保持原单金额 ¥${formatYuan(bill.amountCents)}"
                            }) { useScreenshot = it }
                        }
                    }
                }
                OutlinedTextField(
                    purpose, {
                        purpose = it
                        purposePrefilled = false
                    }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text("花在哪了？") }, singleLine = true, shape = RoundedCornerShape(15.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (purpose.isNotBlank()) save(purpose) })
                )
                if (purposePrefilled) Hint("已按截图识别预填，可直接保存或微调")
                val suggestions = (listOf(receipt?.itemSummary.orEmpty()) + receipt?.suggestedNotes.orEmpty())
                    .filter { it.isNotBlank() }.distinct()
                if (suggestions.isNotEmpty()) {
                    Hint("截图推荐用途")
                    Choices(suggestions, null, { it }) {
                        purpose = it
                        purposePrefilled = false
                    }
                }
                if (recent.isNotEmpty()) {
                    Choices(recent, null, { it }) {
                        purpose = it
                        save(it)
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("之后再说") }
                    TextButton(
                        onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !recognizing
                    ) { Text("识图补全") }
                    TextButton(onClick = onIgnore) { Text("误报", color = colors.error) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { save(purpose) }, enabled = purpose.isNotBlank()) { Text("保存") }
                }
            }
        }
    }
}

@Composable
private fun PromptTicket(bill: BillRecordEntity) {
    val colors = MaterialTheme.colorScheme
    val tint = tone(0xFFFFF3DF, 0xFF403120)
    val ink = tone(0xFFA45A0D, 0xFFFFC57D)
    val seam = 0.54f
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface)) {
        Canvas(Modifier.matchParentSize()) {
            val x = size.width * seam
            val radius = 6.dp.toPx()
            val dash = 3.dp.toPx()
            drawRect(tint, Offset(x, 0f), Size(size.width - x, size.height))
            drawLine(
                ink.copy(alpha = 0.35f), Offset(x, radius), Offset(x, size.height - radius), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))
            )
            drawCircle(colors.surfaceVariant, radius, Offset(x, 0f))
            drawCircle(colors.surfaceVariant, radius, Offset(x, size.height))
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(seam).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                ChannelMark(bill.channelEnum)
                Column {
                    Text(bill.channelEnum.label, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    if (bill.merchant.isNotBlank()) {
                        Text(
                            bill.merchant, fontSize = 12.sp, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Hint(bill.txnTimeMillis.stamp())
                }
            }
            Column(
                Modifier.weight(1f - seam).padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CungenAmountText(
                    bill.amountCents, Modifier.horizontalScroll(rememberScrollState()),
                    if (bill.directionEnum == BillDirection.EXPENSE) "-" else "+", 29, ink
                )
                Text("已暂存 · 划走不丢", color = ink, fontSize = 12.sp)
            }
        }
    }
}
