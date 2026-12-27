package com.autobill.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.formatYuan
import com.autobill.app.ocr.MatchReason
import com.autobill.app.ocr.OcrImportKind
import com.autobill.app.ocr.OcrMatchResult
import com.autobill.app.ocr.ReceiptMatcher
import com.autobill.app.ui.AutoBillViewModel
import com.autobill.app.ui.components.BillField
import com.autobill.app.ui.components.ChannelMark
import com.autobill.app.ui.components.Choices
import com.autobill.app.ui.components.CungenAmountText
import com.autobill.app.ui.components.Hint
import com.autobill.app.ui.components.PageTitle
import com.autobill.app.ui.components.PaperCard
import com.autobill.app.ui.components.TransactionTime
import com.autobill.app.ui.components.amountCents
import com.autobill.app.ui.stamp

@Composable
fun ImportScreen(model: AutoBillViewModel, pick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val match = model.match
    val error = model.importError
    val active = model.remaining > 0
    key(model.importIndex) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)
        ) {
            PageTitle("导入") {
                if (active) Hint("含当前还剩 ${model.remaining} 张")
            }
            when {
                error != null -> PaperCard {
                    Text("未能读取截图", fontWeight = FontWeight.Bold, color = colors.error)
                    Text(error)
                }
                match?.receipt?.kind == OcrImportKind.SUMMARY_ONLY -> SummaryCheck(match)
                match != null -> ReceiptPreview(model, match)
                active -> PaperCard {
                    Text("正在本机识别截图…", fontWeight = FontWeight.Bold)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Hint("识别后逐张核对，确认前不会写入账单。")
                }
                else -> {
                    Column(
                        Modifier.fillMaxWidth().background(colors.primaryContainer, RoundedCornerShape(24.dp))
                            .clickable(onClick = pick).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(42.dp), tint = colors.onPrimaryContainer)
                        Text("导入支付详情截图", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.onPrimaryContainer)
                        Text("离线识别 · 只读取所选图片", color = colors.onPrimaryContainer, fontSize = 13.sp)
                        Button(onClick = pick) { Text("从相册选择") }
                    }
                    PaperCard {
                        Text("也可以从截图直接分享", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        for (channel in listOf(BillChannel.WECHAT, BillChannel.ALIPAY, BillChannel.CMB)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ChannelMark(channel)
                                Text(when (channel) {
                                    BillChannel.WECHAT -> "微信支付 → 账单 → 交易详情"
                                    BillChannel.ALIPAY -> "支付宝 → 我的 → 账单 → 账单详情"
                                    BillChannel.CMB -> "招行（95555 短信 / 招行 App）→ 交易详情"
                                    BillChannel.MANUAL -> ""
                                })
                            }
                        }
                        HorizontalDivider()
                        Hint("支持微信、支付宝和招行（95555 短信 / 招行 App）。每张截图保留一笔交易的金额、时间与单号。在系统相册选中一张或多张，点「分享」并选择 Auto_Bill。")
                        Hint("只含总额的日报用于核对支出，不会生成交易。原图不留存。")
                    }
                }
            }
            if (match != null || error != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = pick, enabled = !model.saving) { Text("追加截图") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = model::recognizeNext, enabled = !model.saving) {
                        Text(when {
                            model.remaining > 1 -> "下一张，跳过当前"
                            match?.receipt?.kind == OcrImportKind.SUMMARY_ONLY -> "完成核对"
                            else -> "放弃本张"
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCheck(result: OcrMatchResult) {
    val receipt = result.receipt
    PaperCard {
        Text("汇总核对", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Hint("${receipt.channel?.label ?: "全部渠道"} · 截图支出合计")
        receipt.summaryTotalCents?.let { CungenAmountText(it, size = 33) }
        receipt.summaryCount?.let { Text("截图共 $it 笔") }
        HorizontalDivider()
        Text(result.summaryCheckNote.orEmpty(), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        receipt.warnings.filterNot { it == result.summaryCheckNote }.forEach { Hint(it) }
        Hint("仅核对合计，不生成交易。核对口径为已完成与待补用途的支出。")
    }
}

@Composable
private fun ReceiptPreview(model: AutoBillViewModel, initial: OcrMatchResult) {
    val raw = initial.receipt
    var channel by rememberSaveable { mutableStateOf(raw.channel) }
    var direction by rememberSaveable { mutableStateOf(raw.direction) }
    var amount by rememberSaveable { mutableStateOf(raw.amountCents?.let(::formatYuan).orEmpty()) }
    var time by rememberSaveable { mutableStateOf(raw.txnTimeMillis) }
    var merchant by rememberSaveable { mutableStateOf(raw.merchant) }
    var txnId by rememberSaveable { mutableStateOf(raw.platformTxnId.orEmpty()) }
    val initialPurpose = initial.candidates.firstOrNull { it.record.id == initial.suggestedRecordId }
        ?.record?.purpose.orEmpty()
    var purpose by rememberSaveable {
        mutableStateOf(if (initialPurpose.isBlank()) raw.itemSummary else "")
    }
    var purposePrefilled by rememberSaveable {
        mutableStateOf(initialPurpose.isBlank() && raw.itemSummary.isNotBlank())
    }
    val cents = amount.amountCents()
    val input = raw.copy(
        channel = channel, direction = direction, amountCents = cents, txnTimeMillis = time,
        merchant = merchant, platformTxnId = txnId.trim().ifEmpty { null }
    )
    val result = remember(input, model.records) {
        if (input == raw) initial else ReceiptMatcher.match(input, model.records)
    }
    val options = result.candidates
    val ids = options.map { it.record.id }
    var selection by rememberSaveable(ids) { mutableStateOf(result.suggestedRecordId) }
    val original = options.firstOrNull { it.record.id == selection }?.record
    val conflict = original != null && cents != null && original.amountCents != cents
    var useScreenshot by rememberSaveable(selection, cents, original?.amountCents) { mutableStateOf<Boolean?>(null) }
    val existingPurpose = original?.purpose.orEmpty()
    val valid = channel != null && cents != null && !model.saving &&
        (options.isEmpty() || original != null || selection == 0L) && (!conflict || useScreenshot != null)
    val colors = MaterialTheme.colorScheme
    PaperCard {
        Text("核对截图信息", fontWeight = FontWeight.Bold, fontSize = 19.sp)
        if (raw.warnings.isNotEmpty()) Hint(raw.warnings.joinToString(" · "))
        if (raw.paymentMethod.isNotBlank()) Hint("支付方式 · ${raw.paymentMethod}")
        Choices(BillChannel.entries, channel, { it.label }) { channel = it }
        Choices(BillDirection.entries, direction, { it.label }) { direction = it }
        BillField("截图金额（元）", amount, money = true) { amount = it }
        BillField("商户", merchant) { merchant = it }
        TransactionTime(time) { time = it }
        if (time == null) Hint("未选时间时，补录按导入时间保存，合并则保留原单时间。")
        BillField("交易单号", txnId) { txnId = it }
    }
    PaperCard {
        Text(
            when {
                result.requiresManualChoice -> "请选择对应的原单"
                options.isEmpty() -> "未匹配到原单"
                else -> "匹配到一笔账单"
            },
            fontSize = 18.sp, fontWeight = FontWeight.Bold
        )
        options.forEach { candidate ->
            val bill = candidate.record
            SelectRow(
                selection == bill.id,
                "${bill.txnTimeMillis.stamp()} · ${bill.channelEnum.label} · ¥${formatYuan(bill.amountCents)}",
                listOf(bill.purpose, bill.merchant, candidate.reason.label).filter(String::isNotBlank).joinToString(" · ")
            ) { selection = bill.id }
        }
        if (options.isNotEmpty() && options.none { it.reason == MatchReason.EXACT_TXN_ID }) {
            SelectRow(selection == 0L, "都不是，另行补录", "确认是一笔不同的交易再选择") { selection = 0L }
        }
        if (original != null) {
            Hint("合并保留原单渠道、方向、已有商户和单号，补充缺失信息。")
            if (conflict) {
                Text("金额冲突，请选择保留的金额", fontWeight = FontWeight.Bold, color = colors.error)
                SelectRow(useScreenshot == false, "原单 ¥${formatYuan(original.amountCents)}") { useScreenshot = false }
                SelectRow(useScreenshot == true, "截图 ¥${formatYuan(requireNotNull(cents))}") { useScreenshot = true }
            }
        }
        if (existingPurpose.isNotBlank()) {
            Text("用途 · $existingPurpose", fontWeight = FontWeight.Bold)
            Hint("已填写的用途会保留")
        } else {
            BillField("手填用途（可留空）", purpose) {
                purpose = it
                purposePrefilled = false
            }
            if (purposePrefilled) Hint("已按截图商品说明预填，可修改")
            val suggestions = (listOf(raw.itemSummary) + raw.suggestedNotes)
                .filter { it.isNotBlank() }.distinct()
            if (suggestions.isNotEmpty()) {
                Choices(suggestions, null, { it }) {
                    purpose = it
                    purposePrefilled = false
                }
            }
        }
        if (raw.kind == OcrImportKind.UNKNOWN) Hint("请先核实为单笔交易，无法确定时可存为待确认。")
        Button(
            onClick = { model.saveOcr(input, original?.id, existingPurpose.ifBlank { purpose }, false, useScreenshot == true) },
            modifier = Modifier.fillMaxWidth(), enabled = valid
        ) { Text(if (original == null) "确认补录" else "合并到所选账单") }
        if (original == null) {
            OutlinedButton(
                onClick = { model.saveOcr(input, null, purpose, true, false) },
                modifier = Modifier.fillMaxWidth(), enabled = valid
            ) { Text("存为待确认 · 暂不计入支出") }
        }
    }
}

@Composable
private fun SelectRow(selected: Boolean, title: String, detail: String = "", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        RadioButton(selected, onClick = null)
        Column {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (detail.isNotBlank()) Hint(detail)
        }
    }
}
