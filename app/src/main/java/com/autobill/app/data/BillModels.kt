package com.autobill.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.math.BigDecimal

enum class BillChannel(val label: String) {
    WECHAT("微信支付"), ALIPAY("支付宝"), CMB("招商银行"), MANUAL("手动记账")
}

enum class BillDirection(val label: String) {
    EXPENSE("支出"), INCOME("收入"), REFUND("退款")
}

enum class BillStatus(val label: String) {
    PENDING("待补用途"), COMPLETED("已完成"), CANDIDATE("待确认"), IGNORED("已忽略")
}

enum class TimeSource(val label: String) {
    TRANSACTION_ACTUAL("实际交易时间"), NOTIFICATION_POSTED("通知时间"), IMPORT_TIME("导入时间")
}

@Entity(
    tableName = "bill_records",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["txnTimeMillis"]),
        Index(value = ["platformTxnId"]),
        Index(value = ["notifKeyHash"]),
        Index(value = ["channel", "amountCents", "direction", "txnTimeMillis"])
    ]
)
data class BillRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String,
    val channel: String,
    val direction: String,
    val amountCents: Long,
    val currency: String = "CNY",
    val merchant: String = "",
    val purpose: String = "",
    val status: String,
    val txnTimeMillis: Long,
    val timeSource: String,
    val notificationPostedMillis: Long? = null,
    val importedMillis: Long? = null,
    val platformTxnId: String? = null,
    val notifKeyHash: String? = null,
    val ocrAmountCents: Long? = null,
    val ocrConflictNote: String? = null,
    val relatedRecordId: Long? = null,
    val sourceFlags: String = "",
    val createdAtMillis: Long,
    val updatedAtMillis: Long
) {
    val channelEnum get() = BillChannel.valueOf(channel)
    val directionEnum get() = BillDirection.valueOf(direction)
    val statusEnum get() = BillStatus.valueOf(status)
    val timeSourceEnum get() = TimeSource.valueOf(timeSource)
    val isCountedAsExpense: Boolean
        get() = directionEnum == BillDirection.EXPENSE &&
            (statusEnum == BillStatus.PENDING || statusEnum == BillStatus.COMPLETED)
    val hasConflict: Boolean get() = !ocrConflictNote.isNullOrBlank() ||
        (ocrAmountCents != null && ocrAmountCents != amountCents)
}

data class BillSummaryStats(
    val expenseCents: Long,
    val completedExpenseCents: Long,
    val pendingExpenseCents: Long,
    val expenseCount: Int,
    val completedCount: Int,
    val pendingCount: Int,
    val candidateCount: Int,
    val ignoredCount: Int,
    val incomeCents: Long,
    val refundCents: Long
)

fun computeSummary(records: List<BillRecordEntity>): BillSummaryStats {
    var completed = 0L
    var pending = 0L
    var income = 0L
    var refunds = 0L
    var completedCount = 0
    var pendingCount = 0
    var candidates = 0
    var ignored = 0
    for (record in records) {
        when {
            record.statusEnum == BillStatus.CANDIDATE -> candidates++
            record.statusEnum == BillStatus.IGNORED -> ignored++
            record.directionEnum == BillDirection.INCOME -> income += record.amountCents
            record.directionEnum == BillDirection.REFUND -> refunds += record.amountCents
            record.statusEnum == BillStatus.COMPLETED -> {
                completed += record.amountCents
                completedCount++
            }
            else -> {
                pending += record.amountCents
                pendingCount++
            }
        }
    }
    return BillSummaryStats(
        expenseCents = completed + pending,
        completedExpenseCents = completed,
        pendingExpenseCents = pending,
        expenseCount = completedCount + pendingCount,
        completedCount = completedCount,
        pendingCount = pendingCount,
        candidateCount = candidates,
        ignoredCount = ignored,
        incomeCents = income,
        refundCents = refunds
    )
}

data class DiagnosticEvent(
    val timestampMillis: Long,
    val packageName: String,
    val channelId: String?,
    val outcome: String,
    val detail: String
)

fun formatYuan(cents: Long): String = BigDecimal.valueOf(cents, 2).toPlainString()

private val yuanPattern = Regex("""[¥￥]?\s*([+-]?(?:\d{1,3}(?:,\d{3})+|\d+))(?:\.(\d{1,2}))?\s*元?""")

fun parseYuanToCents(raw: String): Long? {
    val match = yuanPattern.matchEntire(raw.trim()) ?: return null
    val (yuan, fraction) = match.destructured
    return (yuan.replace(",", "") + fraction.padEnd(2, '0')).toLongOrNull()
}
