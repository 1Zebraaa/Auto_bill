package com.autobill.app.ocr

import com.autobill.app.data.BillDirection
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.TimeSource
import com.autobill.app.data.formatYuan
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

object ReceiptMatcher {
    private const val MINUTE = 60_000L

    fun match(
        receipt: ParsedReceipt,
        existingRecords: List<BillRecordEntity>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): OcrMatchResult {
        val empty = OcrMatchResult(receipt, emptyList(), null, false, false)
        val time = receipt.txnTimeMillis
        fun dateOf(millis: Long) = Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDate()
        val day = time?.let(::dateOf) ?: LocalDate.now(zoneId)
        val channel = receipt.channel?.name
        val records = existingRecords.filter {
            it.status != BillStatus.IGNORED.name && (channel == null || it.channel == channel)
        }
        if (receipt.kind == OcrImportKind.SUMMARY_ONLY) {
            if (ReceiptOcrParser.WEEKLY_NOTE in receipt.warnings) {
                return empty.copy(summaryCheckNote = ReceiptOcrParser.WEEKLY_NOTE)
            }
            val total = receipt.summaryTotalCents
                ?: return empty.copy(summaryCheckNote = "缺少汇总金额，无法核对")
            val sum = records.filter {
                it.direction == BillDirection.EXPENSE.name && dateOf(it.txnTimeMillis) == day &&
                    (it.status == BillStatus.PENDING.name || it.status == BillStatus.COMPLETED.name)
            }.sumOf { it.amountCents }
            val comparison = if (sum == total) "与截图一致" else "与截图差额 ¥${formatYuan(abs(total - sum))}"
            return empty.copy(summaryCheckNote = "$day 已计入支出 ¥${formatYuan(sum)}，$comparison")
        }
        if (receipt.kind != OcrImportKind.SINGLE_RECEIPT) return empty

        val amount = receipt.amountCents
        if (channel != null && !receipt.platformTxnId.isNullOrBlank()) {
            val exact = records.filter { it.platformTxnId == receipt.platformTxnId }.map {
                val diff = if (amount == null) 0L else abs(it.amountCents - amount)
                ReceiptMatchCandidate(it, 100, MatchReason.EXACT_TXN_ID, diff)
            }
            if (exact.isNotEmpty()) {
                return OcrMatchResult(
                    receipt, exact, exact.singleOrNull()?.record?.id,
                    exact.size > 1, exact.any { it.amountDiffCents != 0L }
                )
            }
        }
        if (amount == null) return empty
        val sameDirection = records.filter { it.direction == receipt.direction.name }
        val candidates = sameDirection.mapNotNull { record ->
            if (record.amountCents != amount || dateOf(record.txnTimeMillis) != day) return@mapNotNull null
            val window = if (record.timeSource == TimeSource.NOTIFICATION_POSTED.name) 120 * MINUTE else 15 * MINUTE
            val delta = time?.let { abs(record.txnTimeMillis - it) }
            if (delta != null && delta > window) return@mapNotNull null
            val score = if (delta == null) 60 else 95 - (delta * 25 / window).toInt()
            ReceiptMatchCandidate(record, score, MatchReason.EXACT_TIME_AMOUNT)
        }.sortedByDescending { it.score }

        if (candidates.size > 1) {
            return empty.copy(
                candidates = candidates.map { it.copy(reason = MatchReason.AMBIGUOUS_MULTI) },
                requiresManualChoice = true
            )
        }
        if (candidates.size == 1) {
            return empty.copy(candidates = candidates, suggestedRecordId = candidates.single().record.id)
        }
        if (time == null || channel == null || receipt.merchant.isBlank()) return empty
        val conflict = sameDirection.singleOrNull {
            it.merchant.trim() == receipt.merchant.trim() && it.amountCents != amount &&
                abs(it.txnTimeMillis - time) <= 5 * MINUTE
        } ?: return empty
        val candidate = ReceiptMatchCandidate(
            conflict, 50, MatchReason.AMOUNT_CONFLICT, abs(conflict.amountCents - amount)
        )
        return empty.copy(candidates = listOf(candidate), requiresManualChoice = true, hasAmountConflict = true)
    }
}
