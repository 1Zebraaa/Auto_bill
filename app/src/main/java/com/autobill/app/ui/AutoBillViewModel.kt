package com.autobill.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.autobill.app.AutoBillApp
import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.TimeSource
import com.autobill.app.data.formatYuan
import com.autobill.app.data.isNotificationListenerEnabled
import com.autobill.app.export.CsvExporter
import com.autobill.app.notification.paymentScope
import com.autobill.app.notification.simulateWeChatPayment
import com.autobill.app.ocr.BitmapTileOcrEngine
import com.autobill.app.ocr.OcrImportKind
import com.autobill.app.ocr.ParsedReceipt
import com.autobill.app.ocr.ReceiptMatcher
import com.autobill.app.ocr.ReceiptOcrParser
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab(val label: String) {
    PENDING("待办"), LEDGER("账单"), IMPORT("导入"), SETTINGS("设置")
}

enum class PendingFilter(val label: String) {
    ALL("全部待补"), YESTERDAY("昨日待补"), REVIEW("冲突与待确认")
}

enum class Period(val label: String) {
    TODAY("今日"), YESTERDAY("昨日"), MONTH("本月"), ALL("全部")
}

enum class StatusGroup(val label: String) {
    ALL("全部状态"), COUNTED("计入支出"), PENDING("待补用途"), COMPLETE("已完成"),
    REVIEW("待确认"), CONFLICT("金额冲突"), IGNORED("已忽略"), INCOME("收入"), REFUND("退款");

    fun accepts(record: BillRecordEntity) = when (this) {
        ALL -> true
        COUNTED -> record.isCountedAsExpense
        PENDING -> record.statusEnum == BillStatus.PENDING
        COMPLETE -> record.statusEnum == BillStatus.COMPLETED
        REVIEW -> record.statusEnum == BillStatus.CANDIDATE
        CONFLICT -> record.hasConflict
        IGNORED -> record.statusEnum == BillStatus.IGNORED
        INCOME -> record.directionEnum == BillDirection.INCOME
        REFUND -> record.directionEnum == BillDirection.REFUND
    }
}

fun Long.localTime() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())
private val stampFormat = DateTimeFormatter.ofPattern("MM/dd HH:mm")
fun Long.stamp(): String = localTime().format(stampFormat)

data class EditorTarget(
    val record: BillRecordEntity?,
    val guide: Boolean = false,
    val autoPickImage: Boolean = false
)

class AutoBillViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as AutoBillApp).container
    private val repository = container.repository
    private val alerts = container.alertNotifier
    val settings = container.preferences.state
    val rawLogStats = container.rawNotificationLogger.stats
    val listener = container.listenerStatusStore.state
    private val notices = Channel<String>(Channel.BUFFERED)
    val messages = notices.receiveAsFlow()

    var records by mutableStateOf(emptyList<BillRecordEntity>())
        private set
    var today by mutableStateOf(LocalDate.now())
        private set
    var listenerEnabled by mutableStateOf(false)
        private set
    var notificationsEnabled by mutableStateOf(false)
        private set
    var overlayEnabled by mutableStateOf(false)
        private set
    var tab by mutableStateOf(Tab.PENDING)
    var pendingFilter by mutableStateOf(PendingFilter.ALL)
    var period by mutableStateOf(Period.MONTH)
    var channel by mutableStateOf<BillChannel?>(null)
    var group by mutableStateOf(StatusGroup.ALL)
    var keyword by mutableStateOf("")
    var editor by mutableStateOf<EditorTarget?>(null)
        private set

    init {
        viewModelScope.launch { repository.records.collect { records = it } }
    }

    val pending by derivedStateOf {
        records.filter { it.statusEnum == BillStatus.PENDING }
    }
    val review by derivedStateOf {
        records.filter { it.statusEnum != BillStatus.IGNORED && (it.hasConflict || it.statusEnum == BillStatus.CANDIDATE) }
    }
    val outstandingCount by derivedStateOf { (pending + review).distinctBy { it.id }.size }
    val pendingRows by derivedStateOf {
        when (pendingFilter) {
            PendingFilter.ALL -> pending
            PendingFilter.YESTERDAY -> pending.filter { it.txnTimeMillis.localTime().toLocalDate() == today.minusDays(1) }
            PendingFilter.REVIEW -> review
        }
    }
    val ledger by derivedStateOf {
        val query = keyword.trim()
        records.filter { bill ->
            val date = bill.txnTimeMillis.localTime().toLocalDate()
            val inPeriod = when (period) {
                Period.TODAY -> date == today
                Period.YESTERDAY -> date == today.minusDays(1)
                Period.MONTH -> date.year == today.year && date.month == today.month
                Period.ALL -> true
            }
            inPeriod && (channel == null || bill.channelEnum == channel) && group.accepts(bill) &&
                (query.isEmpty() || listOf(
                    bill.merchant, bill.purpose, bill.platformTxnId.orEmpty(),
                    bill.channelEnum.label, formatYuan(bill.amountCents)
                ).any { it.contains(query, ignoreCase = true) })
        }
    }

    fun openLedger(range: Period) {
        dismissEditor()
        period = range
        channel = null
        group = StatusGroup.ALL
        keyword = ""
        tab = Tab.LEDGER
    }

    fun refreshPermissions(context: Context) {
        today = LocalDate.now()
        refreshRawLogStats()
        listenerEnabled = isNotificationListenerEnabled(context)
        notificationsEnabled = (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        overlayEnabled = Settings.canDrawOverlays(context)
    }

    fun openNotification(id: Long, guide: Boolean) {
        viewModelScope.launch {
            val record = repository.getById(id)
            if (record == null) notices.send("这笔账单已删除")
            else showEditor(record, guide)
        }
    }

    fun showEditor(record: BillRecordEntity? = null, guide: Boolean = false, autoPickImage: Boolean = false) {
        editor = EditorTarget(record, guide, autoPickImage)
    }

    fun consumeEditorImagePick() {
        editor = editor?.copy(autoPickImage = false)
    }

    fun dismissEditor() {
        editor = null
    }

    private val saves = mutableMapOf<Long, Job>()
    val drafts = mutableStateMapOf<Long, String>()

    fun typePurpose(id: Long, value: String) {
        cancelDraft(id)
        drafts[id] = value
        if (value.isBlank()) return
        saves[id] = viewModelScope.launch {
            delay(1_000)
            saveQuickPurpose(id, value)
        }
    }

    private fun cancelDraft(id: Long) {
        saves.remove(id)?.cancel()
        drafts.remove(id)
    }

    fun saveQuickPurpose(id: Long, value: String) {
        cancelDraft(id)
        if (value.isBlank()) return
        viewModelScope.launch {
            container.database.withTransaction {
                val bill = repository.getById(id) ?: return@withTransaction
                if (bill.statusEnum == BillStatus.IGNORED) return@withTransaction
                repository.update(bill.copy(
                    purpose = value.trim(), status = BillStatus.COMPLETED.name,
                    updatedAtMillis = System.currentTimeMillis()
                ))
            }
            alerts.cancelCaptureAlert(id)
            notices.send("用途已保存")
        }
    }

    fun markIgnored(id: Long) {
        cancelDraft(id)
        viewModelScope.launch {
            repository.markIgnored(id)
            alerts.cancelCaptureAlert(id)
            notices.send("已忽略，可在账单中恢复")
        }
    }

    fun restoreToPending(id: Long) {
        viewModelScope.launch { repository.restoreToPending(id) }
    }

    fun confirmCandidate(bill: BillRecordEntity) {
        viewModelScope.launch {
            repository.update(bill.copy(
                status = statusFor(bill.purpose).name, updatedAtMillis = System.currentTimeMillis()
            ))
            notices.send("已确认账单")
        }
    }

    fun deleteRecord(id: Long) {
        cancelDraft(id)
        dismissEditor()
        viewModelScope.launch {
            repository.deleteById(id)
            alerts.cancelCaptureAlert(id)
            notices.send("账单已删除")
        }
    }

    fun saveRecordEdit(
        original: BillRecordEntity?, channel: BillChannel, direction: BillDirection,
        amount: Long, merchant: String, purpose: String, time: Long, txnId: String,
        status: BillStatus, relatedId: Long?, resolveConflict: Boolean,
        ocrReceipt: ParsedReceipt? = null
    ) {
        original?.let { cancelDraft(it.id) }
        dismissEditor()
        viewModelScope.launch {
            val saved = container.database.withTransaction {
                val source = if (original != null && time == original.txnTimeMillis) original.timeSourceEnum
                    else TimeSource.TRANSACTION_ACTUAL
                val bill = repository.saveManualRecord(
                    channel, direction, amount, merchant, purpose, time, original?.id, status, txnId, source
                )
                val ocrAmount = ocrReceipt?.amountCents
                val ocrConflict = ocrAmount != null && ocrAmount != amount
                val updated = bill.copy(
                    platformTxnId = txnId.trim().ifEmpty { null },
                    importedMillis = if (ocrReceipt == null) bill.importedMillis else System.currentTimeMillis(),
                    relatedRecordId = relatedId.takeIf { direction == BillDirection.REFUND },
                    ocrAmountCents = if (resolveConflict) null else ocrAmount ?: bill.ocrAmountCents,
                    ocrConflictNote = when {
                        resolveConflict -> null
                        ocrConflict -> "截图金额与原账单不一致，已保留原金额"
                        ocrReceipt != null -> null
                        else -> bill.ocrConflictNote
                    },
                    sourceFlags = if (ocrReceipt == null) bill.sourceFlags
                        else (bill.sourceFlags.split(',') + "OCR").filter { it.isNotEmpty() }
                            .distinct().joinToString(",")
                )
                if (updated != bill) repository.update(updated)
                updated
            }
            if (status != BillStatus.PENDING) alerts.cancelCaptureAlert(saved.id)
            notices.send("已保存 · ¥${formatYuan(amount)}")
        }
    }

    private val images = ArrayDeque<Uri>()
    var remaining by mutableStateOf(0)
        private set
    var importIndex by mutableStateOf(0)
        private set
    var receipt by mutableStateOf<ParsedReceipt?>(null)
        private set
    var importError by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set

    fun enqueueImages(uris: List<Uri>) {
        dismissEditor()
        tab = Tab.IMPORT
        if (uris.isEmpty()) {
            notices.trySend("分享中没有可读取的图片，请从相册重新选择")
            return
        }
        images.addAll(uris)
        if (remaining == 0) recognizeNext() else remaining += uris.size
    }

    fun recognizeNext() {
        receipt = null
        importError = null
        remaining = images.size
        if (images.isEmpty()) return
        importIndex++
        val uri = images.removeFirst()
        viewModelScope.launch {
            try {
                val lines = BitmapTileOcrEngine.recognizeLines(getApplication(), uri)
                if (lines.isEmpty()) {
                    importError = "未识别到文字，请选择清晰、完整的账单详情截图。"
                    return@launch
                }
                receipt = withContext(Dispatchers.Default) { ReceiptOcrParser.parse(lines) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                importError = "截图读取或识别失败，请重新选图。${error.localizedMessage.orEmpty()}"
            }
        }
    }

    val match by derivedStateOf { receipt?.let { ReceiptMatcher.match(it, records) } }

    fun saveOcr(input: ParsedReceipt, selectedId: Long?, purpose: String, candidate: Boolean, useScreenshot: Boolean) {
        if (saving || input.kind == OcrImportKind.SUMMARY_ONLY) return
        saving = true
        viewModelScope.launch {
            val amount = requireNotNull(input.amountCents)
            val channel = requireNotNull(input.channel)
            val now = System.currentTimeMillis()
            val status = if (candidate) BillStatus.CANDIDATE else statusFor(purpose)
            val saved = container.database.withTransaction {
                if (selectedId == null && input.platformTxnId != null) {
                    val duplicate = repository.records.first().any {
                        it.channelEnum == channel && it.platformTxnId == input.platformTxnId
                    }
                    if (duplicate) return@withTransaction false
                }
                if (selectedId == null) {
                    repository.insert(BillRecordEntity(
                        uuid = UUID.randomUUID().toString(), channel = channel.name,
                        direction = input.direction.name, amountCents = amount, merchant = input.merchant.trim(),
                        purpose = purpose.trim(), status = status.name, txnTimeMillis = input.txnTimeMillis ?: now,
                        timeSource = if (input.txnTimeMillis == null) TimeSource.IMPORT_TIME.name
                            else TimeSource.TRANSACTION_ACTUAL.name,
                        importedMillis = now, platformTxnId = input.platformTxnId, ocrAmountCents = amount,
                        sourceFlags = "OCR", createdAtMillis = now, updatedAtMillis = now
                    ))
                } else {
                    val merged = repository.saveOrMergeOcrReceipt(
                        channel, input.direction, amount, input.merchant, purpose, input.txnTimeMillis,
                        input.platformTxnId, selectedId, now, status
                    )
                    if (merged.hasConflict) {
                        repository.update(merged.copy(
                            amountCents = if (useScreenshot) amount else merged.amountCents,
                            ocrAmountCents = if (useScreenshot) amount else null,
                            ocrConflictNote = null
                        ))
                    }
                }
                true
            }
            saving = false
            if (!saved) {
                notices.send("此渠道已有相同交易单号，请核对原账单")
                return@launch
            }
            if (selectedId != null && status == BillStatus.COMPLETED) alerts.cancelCaptureAlert(selectedId)
            recognizeNext()
            notices.send(when {
                selectedId != null -> "已补全原账单"
                candidate -> "已存为待确认，暂不计入支出"
                else -> "已补录账单"
            })
        }
    }

    fun updateRawNotificationLog(enabled: Boolean) {
        container.preferences.setRawNotificationLogEnabled(enabled)
    }

    fun refreshRawLogStats() {
        viewModelScope.launch { container.rawNotificationLogger.refreshStats() }
    }

    fun exportRawNotificationLog(context: Context, uri: Uri) {
        val resolver = context.contentResolver
        viewModelScope.launch {
            try {
                val stats = withContext(Dispatchers.IO) {
                    val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("无法打开文件")
                    stream.use { container.rawNotificationLogger.exportTo(it) }
                }
                notices.send("已导出原始日志 · ${stats.entryCount} 条")
            } catch (error: IOException) {
                notices.send("原始日志导出失败 · ${error.localizedMessage}")
            } catch (error: SecurityException) {
                notices.send("无权写入原始日志，请重新选择保存位置")
            }
        }
    }

    fun clearRawNotificationLog() {
        viewModelScope.launch {
            container.rawNotificationLogger.clear()
            notices.send("原始采集日志已清空")
        }
    }

    fun exportCsv(context: Context, uri: Uri) {
        val rows = ledger
        val resolver = context.contentResolver
        viewModelScope.launch {
            try {
                val stats = withContext(Dispatchers.IO) {
                    val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException("无法打开文件")
                    stream.use { CsvExporter.exportToOutputStream(rows, it) }
                }
                notices.send("已导出 ${rows.size} 笔 · 计入支出 ¥${formatYuan(stats.expenseCents)}")
            } catch (error: IOException) {
                notices.send("导出失败 · ${error.localizedMessage}")
            } catch (error: SecurityException) {
                notices.send("无法写入，请重新选择保存位置")
            }
        }
    }

    fun runSimulatedWeChat(context: Context) {
        viewModelScope.launch {
            val record = simulateWeChatPayment(context.applicationContext)
            notices.send(if (record == null) "模拟支付未生成记录" else "已暂存 ¥2.50，可在通知栏回复用途")
        }
    }

    fun runDelayedBackgroundSimulation(context: Context) {
        val appContext = context.applicationContext
        notices.trySend("已启动 3 秒倒计时，请立刻切回桌面测试后台弹出")
        paymentScope.launch {
            delay(3_000L)
            simulateWeChatPayment(appContext, "2.50", triggerAutoPopup = true, overrideDelaySeconds = 0)
        }
    }

    fun updateAutoPopup(enabled: Boolean, delaySeconds: Int) {
        container.preferences.setAutoPopup(enabled, delaySeconds)
    }

    fun triggerYesterdaySummary(context: Context) {
        refreshPermissions(context)
        viewModelScope.launch {
            val stats = repository.getYesterdaySummary()
            alerts.postDailySummary(stats)
            notices.send("昨日支出 ¥${formatYuan(stats.expenseCents)} · ${stats.pendingCount} 笔待补")
        }
    }

    fun updateDailySummary(enabled: Boolean, hour: Int, minute: Int) {
        container.preferences.setDailySummary(enabled, hour, minute)
    }
}

fun statusFor(purpose: String) = if (purpose.isBlank()) BillStatus.PENDING else BillStatus.COMPLETED
