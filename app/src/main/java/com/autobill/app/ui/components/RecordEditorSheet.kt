package com.autobill.app.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.formatYuan
import com.autobill.app.ocr.BitmapTileOcrEngine
import com.autobill.app.ocr.OcrImportKind
import com.autobill.app.ocr.ParsedReceipt
import com.autobill.app.ocr.ReceiptOcrParser
import com.autobill.app.ui.AutoBillViewModel
import com.autobill.app.ui.EditorTarget
import com.autobill.app.ui.stamp
import com.autobill.app.ui.statusFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordEditorSheet(model: AutoBillViewModel, target: EditorTarget) {
    val bill = target.record
    ModalBottomSheet(
        onDismissRequest = model::dismissEditor,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                when {
                    target.guide -> "补充这笔账单"
                    bill == null -> "记一笔"
                    else -> "账单详情"
                },
                fontWeight = FontWeight.ExtraBold, fontSize = 24.sp
            )
            RecordForm(model, bill, target.autoPickImage)
        }
    }
}

@Composable
private fun RecordForm(model: AutoBillViewModel, bill: BillRecordEntity?, autoPickImage: Boolean) {
    var channel by rememberSaveable { mutableStateOf(bill?.channelEnum ?: BillChannel.MANUAL) }
    var direction by rememberSaveable { mutableStateOf(bill?.directionEnum ?: BillDirection.EXPENSE) }
    var amount by rememberSaveable { mutableStateOf(bill?.let { formatYuan(it.amountCents) }.orEmpty()) }
    var merchant by rememberSaveable { mutableStateOf(bill?.merchant.orEmpty()) }
    var purpose by rememberSaveable { mutableStateOf(bill?.let { model.drafts[it.id] ?: it.purpose }.orEmpty()) }
    var time by rememberSaveable { mutableStateOf(bill?.txnTimeMillis ?: System.currentTimeMillis()) }
    var txnId by rememberSaveable { mutableStateOf(bill?.platformTxnId.orEmpty()) }
    var status by rememberSaveable {
        mutableStateOf(
            if (bill != null && bill.id in model.drafts) statusFor(purpose)
            else bill?.statusEnum ?: BillStatus.PENDING
        )
    }
    var related by rememberSaveable { mutableStateOf(bill?.relatedRecordId) }
    var resolved by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var receipt by remember { mutableStateOf<ParsedReceipt?>(null) }
    var recognizing by rememberSaveable { mutableStateOf(false) }
    var ocrMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var purposePrefilled by rememberSaveable { mutableStateOf(false) }
    val cents = amount.amountCents()
    val validStatus = status != BillStatus.COMPLETED || purpose.isNotBlank()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !recognizing) {
            scope.launch {
                recognizing = true
                ocrMessage = null
                receipt = null
                try {
                    val lines = BitmapTileOcrEngine.recognizeLines(context, uri)
                    if (lines.isEmpty()) {
                        ocrMessage = "未识别到文字，请选择清晰、完整的单笔账单截图。"
                    } else {
                        val parsed = withContext(Dispatchers.Default) { ReceiptOcrParser.parse(lines) }
                        when (parsed.kind) {
                            OcrImportKind.SUMMARY_ONLY ->
                                ocrMessage = "这张截图是汇总日报，请改选单笔账单详情截图。"
                            OcrImportKind.UNKNOWN ->
                                ocrMessage = "未能确认单笔交易，请改选包含金额、时间或单号的详情截图。"
                            OcrImportKind.SINGLE_RECEIPT -> {
                                receipt = parsed
                                ocrMessage = "OCR 已识别，请核对表单后保存。"
                                if (merchant.isBlank() && parsed.merchant.isNotBlank()) merchant = parsed.merchant
                                if (txnId.isBlank() && !parsed.platformTxnId.isNullOrBlank()) {
                                    txnId = parsed.platformTxnId.orEmpty()
                                }
                                parsed.txnTimeMillis?.let { time = it }
                                if (bill == null) {
                                    parsed.channel?.let { channel = it }
                                    direction = parsed.direction
                                    parsed.amountCents?.let { amount = formatYuan(it) }
                                } else if (channel == BillChannel.MANUAL && parsed.channel != null) {
                                    channel = parsed.channel
                                }
                                val suggestion = parsed.itemSummary.ifBlank {
                                    parsed.suggestedNotes.firstOrNull().orEmpty()
                                }
                                if (purpose.isBlank() && suggestion.isNotBlank()) {
                                    purpose = suggestion
                                    status = BillStatus.COMPLETED
                                    purposePrefilled = true
                                }
                            }
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    ocrMessage = "截图读取或识别失败，请重新选图。"
                } finally {
                    recognizing = false
                }
            }
        }
    }
    LaunchedEffect(autoPickImage) {
        if (autoPickImage) {
            model.consumeEditorImagePick()
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }

    fun save(newStatus: BillStatus) {
        model.saveRecordEdit(
            bill, channel, direction, requireNotNull(cents), merchant, purpose,
            time, txnId, newStatus, related, resolved, receipt
        )
    }

    PaperCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(25.dp), tint = MaterialTheme.colorScheme.primary)
            Column {
                Text("提交截图 · 离线 OCR", fontWeight = FontWeight.Bold)
                Hint("自动补全本单，只读取所选图片")
            }
        }
        OutlinedButton(
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            enabled = !recognizing, modifier = Modifier.fillMaxWidth()
        ) { Text(if (receipt == null) "选择账单详情截图" else "重新选择截图") }
        if (recognizing) {
            Hint("正在本机离线识图…")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        ocrMessage?.let {
            Text(it, color = if (receipt == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
        receipt?.let { parsed ->
            Hint("商户 ${parsed.merchant.ifBlank { "未识别" }} · 单号 ${if (parsed.platformTxnId.isNullOrBlank()) "未识别" else "已识别"}")
            if (merchant != parsed.merchant && parsed.merchant.isNotBlank()) {
                TextButton(onClick = { merchant = parsed.merchant }) { Text("采用截图商户：${parsed.merchant}") }
            }
            if (bill != null && parsed.amountCents != null && parsed.amountCents != cents) {
                OutlinedButton(onClick = {
                    amount = formatYuan(parsed.amountCents)
                    resolved = true
                }) { Text("采用截图金额 ¥${formatYuan(parsed.amountCents)}") }
            }
        }
    }
    if (bill != null) {
        Hint("${bill.timeSourceEnum.label} · ${bill.txnTimeMillis.stamp()}    来源 ${bill.sourceFlags}")
    }
    Choices(BillDirection.entries, direction, { it.label }) { direction = it }
    BillField("金额（元）", amount, money = true) { amount = it }
    if (bill != null && bill.hasConflict) {
        PaperCard {
            Text(if (resolved) "金额已选择，保存后生效" else "截图与原金额不一致", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    amount = formatYuan(bill.amountCents)
                    resolved = true
                }) { Text("原单 ¥${formatYuan(bill.amountCents)}") }
                bill.ocrAmountCents?.let { ocr ->
                    OutlinedButton(onClick = {
                        amount = formatYuan(ocr)
                        resolved = true
                    }) { Text("截图 ¥${formatYuan(ocr)}") }
                }
            }
            if (!resolved) TextButton(onClick = { resolved = true }, enabled = cents != null) { Text("以输入金额为准") }
        }
    }
    BillField("用途", purpose) {
        purpose = it
        purposePrefilled = false
        if (status == BillStatus.COMPLETED || status == BillStatus.PENDING) status = statusFor(it)
    }
    if (purposePrefilled) Hint("已按截图识别预填，可修改")
    val suggestions = (listOf(receipt?.itemSummary.orEmpty()) + receipt?.suggestedNotes.orEmpty())
        .filter { it.isNotBlank() }.distinct()
    if (suggestions.isNotEmpty()) {
        Choices(suggestions, null, { it }) {
            purpose = it
            status = BillStatus.COMPLETED
            purposePrefilled = false
        }
    }
    BillField("商户", merchant) { merchant = it }
    Hint("支付渠道")
    Choices(BillChannel.entries, channel, { it.label }) { channel = it }
    TransactionTime(time) { time = it }
    BillField("交易单号", txnId) { txnId = it }
    if (direction == BillDirection.REFUND) {
        val expenses = remember(model.records, bill?.id) {
            model.records.filter { it.id != bill?.id && it.isCountedAsExpense }
        }
        fun description(item: BillRecordEntity?) = if (item == null) "不关联原单" else
            "${item.txnTimeMillis.stamp()} · ¥${formatYuan(item.amountCents)} · ${item.purpose.ifBlank { item.merchant }}"
        Hint("关联退款原单")
        ChoiceMenu(
            description(expenses.find { it.id == related }), listOf(null) + expenses, ::description
        ) { related = it?.id }
    }
    Hint("账单状态")
    Choices(BillStatus.entries, status, { it.label }) { status = it }
    if (!validStatus) Text("请填写用途后再标为已完成", color = MaterialTheme.colorScheme.error)
    if (status == BillStatus.CANDIDATE || status == BillStatus.IGNORED) Hint("此状态不计入支出")
    Button(
        onClick = { save(status) },
        enabled = cents != null && validStatus, modifier = Modifier.fillMaxWidth()
    ) { Text(if (bill == null) "记入账单" else "保存修改") }
    if (bill != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { deleting = true }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            Spacer(Modifier.weight(1f))
            if (bill.statusEnum == BillStatus.IGNORED) {
                TextButton(onClick = {
                    model.restoreToPending(bill.id)
                    model.dismissEditor()
                }) { Text("恢复为待补") }
            } else {
                TextButton(onClick = {
                    model.markIgnored(bill.id)
                    model.dismissEditor()
                }) { Text("忽略这笔") }
            }
            if (bill.statusEnum == BillStatus.CANDIDATE && status == BillStatus.CANDIDATE) {
                TextButton(
                    onClick = { save(statusFor(purpose)) },
                    enabled = cents != null && (!bill.hasConflict || resolved)
                ) { Text("确认入账") }
            }
        }
        if (deleting) {
            AlertDialog(
                onDismissRequest = { deleting = false },
                title = { Text("删除这笔账单？") },
                text = { Text("¥${formatYuan(bill.amountCents)} · 删除后无法恢复。") },
                confirmButton = {
                    TextButton(onClick = { model.deleteRecord(bill.id) }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } }
            )
        }
    }
}
