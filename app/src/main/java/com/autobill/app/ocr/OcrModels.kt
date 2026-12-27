package com.autobill.app.ocr

import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.BillRecordEntity

enum class OcrImportKind { SINGLE_RECEIPT, SUMMARY_ONLY, UNKNOWN }

data class OcrLine(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class ParsedReceipt(
    val kind: OcrImportKind,
    val channel: BillChannel?,
    val direction: BillDirection,
    val amountCents: Long?,
    val merchant: String,
    val txnTimeMillis: Long?,
    val platformTxnId: String?,
    val paymentMethod: String,
    val isRefundStatus: Boolean,
    val summaryTotalCents: Long? = null,
    val summaryCount: Int? = null,
    val warnings: List<String> = emptyList(),
    val itemSummary: String = "",
    val suggestedNotes: List<String> = emptyList()
)

enum class MatchReason(val label: String) {
    EXACT_TXN_ID("交易单号完全匹配"),
    EXACT_TIME_AMOUNT("渠道、日期与金额匹配"),
    AMOUNT_CONFLICT("同时间近笔金额存在差异"),
    AMBIGUOUS_MULTI("存在多笔同日同额记录，请手动指定"),
    NO_MATCH("未命中已有记录，可新增")
}

data class ReceiptMatchCandidate(
    val record: BillRecordEntity,
    val score: Int,
    val reason: MatchReason,
    val amountDiffCents: Long = 0L
)

data class OcrMatchResult(
    val receipt: ParsedReceipt,
    val candidates: List<ReceiptMatchCandidate>,
    val suggestedRecordId: Long?,
    val requiresManualChoice: Boolean,
    val hasAmountConflict: Boolean,
    val summaryCheckNote: String? = null
)
