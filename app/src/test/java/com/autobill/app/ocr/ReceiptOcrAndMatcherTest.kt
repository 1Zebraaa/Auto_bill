package com.autobill.app.ocr

import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ReceiptOcrAndMatcherTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val time = LocalDateTime.of(2026, 12, 26, 3, 0, 12).atZone(zone).toInstant().toEpochMilli()
    private val txnId = "42000012345678901234"

    private fun parse(vararg rows: String) = ReceiptOcrParser.parse(
        rows.mapIndexed { i, text -> OcrLine(text, 0, i * 40, 400, i * 40 + 30) }, zone
    )

    private fun receipt() = parse("微信支付", "晨光便利店", "-2.50", "支付时间", "2026-12-26 03:00:12")

    private fun record(id: Long, amount: Long = 250, millis: Long = time) = BillRecordEntity(
        id = id, uuid = "bill-$id", channel = BillChannel.WECHAT.name,
        direction = BillDirection.EXPENSE.name, amountCents = amount,
        merchant = "晨光便利店", purpose = "早餐", status = BillStatus.PENDING.name,
        txnTimeMillis = millis, timeSource = TimeSource.TRANSACTION_ACTUAL.name,
        createdAtMillis = millis, updatedAtMillis = millis
    )

    @Test
    fun wechatReadsWrappedIdAndSkipsStatusBar() {
        val result = parse(
            "微信支付", "账单详情", "晨光便利店", "12:30 5G 100%", "-2.50",
            "当前状态", "支付成功", "支付时间", "2026年12月26日 03:00:12",
            "支付方式", "零钱", "交易单号", "4200001234", "5678901234", "商户单号", "1234567890123456"
        )
        assertEquals(OcrImportKind.SINGLE_RECEIPT, result.kind)
        assertEquals(BillChannel.WECHAT, result.channel)
        assertEquals(BillDirection.EXPENSE, result.direction)
        assertEquals(250L, result.amountCents)
        assertEquals("晨光便利店", result.merchant)
        assertEquals(time, result.txnTimeMillis)
        assertEquals("零钱", result.paymentMethod)
        assertEquals(txnId, result.platformTxnId)
    }

    @Test
    fun englishWechatReadsProductMerchantAndWrappedTransactionId() {
        val result = parse(
            "WeChat Pay", "Transaction Details", "Payment Successful", "- CNY 18.50",
            "Current Status", "Completed", "Merchant: Paper Cafe", "Product", "Iced Oat Latte",
            "Payment Time: 2026-12-26 03:00:12", "Payment Method", "Wallet Balance",
            "Transaction ID", "4200001234", "5678901234", "All Bills"
        )
        assertEquals(OcrImportKind.SINGLE_RECEIPT, result.kind)
        assertEquals(BillChannel.WECHAT, result.channel)
        assertEquals(BillDirection.EXPENSE, result.direction)
        assertEquals(1850L, result.amountCents)
        assertEquals("Paper Cafe", result.merchant)
        assertEquals("Iced Oat Latte", result.itemSummary)
        assertEquals(listOf("Iced Oat Latte", "Paper Cafe"), result.suggestedNotes)
        assertEquals(time, result.txnTimeMillis)
        assertEquals("Wallet Balance", result.paymentMethod)
        assertEquals(txnId, result.platformTxnId)
    }

    @Test
    fun englishAlipayReadsOrderNumberAndRefundStatus() {
        val result = parse(
            "ALIPAY", "All Bills", "-42.00 RMB", "Payee", "Example Books",
            "Description: Pocket Atlas", "Created Time", "2026/12/26 03:00:12",
            "Payment Method: Balance", "Order No.: A2026122603000001", "Current Status: Full Refund"
        )
        assertEquals(BillChannel.ALIPAY, result.channel)
        assertEquals(BillDirection.REFUND, result.direction)
        assertTrue(result.isRefundStatus)
        assertEquals(4200L, result.amountCents)
        assertEquals(time, result.txnTimeMillis)
        assertEquals("Balance", result.paymentMethod)
        assertEquals("A2026122603000001", result.platformTxnId)
        assertEquals("Example Books", result.merchant)
        assertEquals("Pocket Atlas", result.itemSummary)
        assertEquals(listOf("Pocket Atlas", "Example Books"), result.suggestedNotes)
        val income = parse("Alipay", "+10 yuan", "Order ID: A2026122603000002", "Item: Demo Item")
        assertEquals(BillDirection.INCOME, income.direction)
        assertEquals(1000L, income.amountCents)
        assertEquals("A2026122603000002", income.platformTxnId)
    }

    @Test
    fun englishBankAndWeixinLabels() {
        for (bank in listOf("CMB", "China Merchants Bank")) {
            val receipt = parse(bank, "Transaction Time: 2026-12-26 03:00:12", "RMB 143.84", "Goods: Demo Ticket")
            assertEquals(BillChannel.CMB, receipt.channel)
            assertEquals(time, receipt.txnTimeMillis)
            assertEquals(14384L, receipt.amountCents)
            assertEquals("Demo Ticket", receipt.itemSummary)
        }
        val refund = parse("Weixin Pay", "2.50 CNY", "Current Status: Refunded")
        assertEquals(BillChannel.WECHAT, refund.channel)
        assertEquals(BillDirection.REFUND, refund.direction)
        assertNull(parse("Alipay", "Order No", txnId).amountCents)
    }

    @Test
    fun englishSummaryNeverCreatesSinglePayment() {
        val daily = parse("Daily Summary", "Yesterday's spending", "Total spent: CNY 15.80", "2 transactions")
        assertEquals(OcrImportKind.SUMMARY_ONLY, daily.kind)
        assertNull(daily.amountCents)
        assertEquals(1580L, daily.summaryTotalCents)
        assertEquals(2, daily.summaryCount)
        assertEquals(LocalDate.now(zone).minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), daily.txnTimeMillis)
        val weekly = parse("Weekly spending", "42 yuan")
        assertEquals(OcrImportKind.SUMMARY_ONLY, weekly.kind)
        assertNull(weekly.amountCents)
        assertNull(weekly.txnTimeMillis)
        assertEquals(4200L, weekly.summaryTotalCents)
        assertTrue(ReceiptOcrParser.WEEKLY_NOTE in weekly.warnings)
    }

    @Test
    fun alipayReadsIncomeAndIgnoresMerchantOrderId() {
        val result = parse(
            "支付宝", "全部账单", "星湖书店", "+100.00", "创建时间：2026/12/26 03:00",
            "付款方式：余额", "商家订单号：9999999999999999", "订单号：A2026122603000001"
        )
        assertEquals(BillChannel.ALIPAY, result.channel)
        assertEquals(BillDirection.INCOME, result.direction)
        assertEquals(10000L, result.amountCents)
        assertEquals("星湖书店", result.merchant)
        assertEquals(time - 12000L, result.txnTimeMillis)
        assertEquals("余额", result.paymentMethod)
        assertEquals("A2026122603000001", result.platformTxnId)
    }

    @Test
    fun refundTakesPrecedenceOverOriginalPaymentSign() {
        val result = parse("微信支付", "-15.80", "当前状态：已全额退款", "收款方：星湖书店")
        assertTrue(result.isRefundStatus)
        assertEquals(BillDirection.REFUND, result.direction)
        assertEquals(1580L, result.amountCents)
        assertEquals("星湖书店", result.merchant)
        assertTrue(result.warnings.any { "时间" in it })
    }

    @Test
    fun orderNumberAloneIsNeverAnAmount() {
        val result = parse("支付宝", "商家订单号", "1234567890123456", "订单号", txnId)
        assertNull(result.amountCents)
        assertTrue(result.warnings.any { "金额" in it })
    }

    @Test
    fun dailySummaryOnlyChecksCountedExpenses() {
        val summary = parse("每日记账", "昨日共支出", "¥15.80", "共2笔")
        assertEquals(OcrImportKind.SUMMARY_ONLY, summary.kind)
        assertNull(summary.amountCents)
        assertEquals(1580L, summary.summaryTotalCents)
        assertEquals(2, summary.summaryCount)
        val day = requireNotNull(summary.txnTimeMillis)
        val records = listOf(
            record(1, 250, day),
            record(2, 1330, day).copy(status = BillStatus.COMPLETED.name),
            record(3, 800, day).copy(status = BillStatus.CANDIDATE.name),
            record(4, 300, day).copy(direction = BillDirection.INCOME.name),
            record(5, 500, day - 1)
        )
        val match = ReceiptMatcher.match(summary, records, zone)
        assertTrue(match.candidates.isEmpty())
        assertNull(match.suggestedRecordId)
        assertTrue("一致" in match.summaryCheckNote.orEmpty())
        val partial = ReceiptMatcher.match(summary, records.drop(1), zone)
        assertTrue("差额 ¥2.50" in partial.summaryCheckNote.orEmpty())
    }

    @Test
    fun twoSameAmountPaymentsNeedExplicitChoice() {
        val match = ReceiptMatcher.match(receipt(), listOf(record(1), record(2, millis = time + 60000)), zone)
        assertTrue(match.requiresManualChoice)
        assertNull(match.suggestedRecordId)
        assertEquals(2, match.candidates.size)
        assertTrue(match.candidates.all { it.reason == MatchReason.AMBIGUOUS_MULTI })
    }

    @Test
    fun platformIdWinsEvenWithAmountDifference() {
        val records = listOf(
            record(1), record(2, 280).copy(platformTxnId = txnId),
            record(3).copy(platformTxnId = txnId, status = BillStatus.IGNORED.name),
            record(4).copy(platformTxnId = txnId, channel = BillChannel.ALIPAY.name)
        )
        val match = ReceiptMatcher.match(receipt().copy(platformTxnId = txnId), records, zone)
        assertEquals(2L, match.suggestedRecordId)
        assertEquals(MatchReason.EXACT_TXN_ID, match.candidates.single().reason)
        assertEquals("早餐", match.candidates.single().record.purpose)
        assertTrue(match.hasAmountConflict)
    }

    @Test
    fun onlyNotificationsGetTwoHourWindow() {
        val later = record(1, millis = time + 7200000)
        val notification = later.copy(id = 2, timeSource = TimeSource.NOTIFICATION_POSTED.name)
        val match = ReceiptMatcher.match(receipt(), listOf(later, notification), zone)
        assertEquals(2L, match.suggestedRecordId)
        assertFalse(match.requiresManualChoice)
    }

    @Test
    fun nearbyMerchantAmountConflictNeedsReview() {
        val match = ReceiptMatcher.match(receipt(), listOf(record(1, 280, time + 300000)), zone)
        assertTrue(match.hasAmountConflict)
        assertNull(match.suggestedRecordId)
        assertEquals(MatchReason.AMOUNT_CONFLICT, match.candidates.single().reason)
        assertEquals(30L, match.candidates.single().amountDiffCents)
    }

    @Test
    fun cmbSmsCardReadsAmountMerchantItemSummaryAndYearlessTime() {
        val result = parse(
            "招商银行",
            "账户支出",
            "-143.84元",
            "招商银行*1234",
            "12月24日 16:26",
            "在GOOGLE *GOOGLE*ONE 01M\\1600 AMPHITHEATRE完成扣款"
        )
        assertEquals(OcrImportKind.SINGLE_RECEIPT, result.kind)
        assertEquals(BillChannel.CMB, result.channel)
        assertEquals(BillDirection.EXPENSE, result.direction)
        assertEquals(14384L, result.amountCents)
        assertEquals("GOOGLE *GOOGLE*ONE 01M", result.merchant)
        assertEquals("GOOGLE *GOOGLE*ONE 01M", result.itemSummary)
        assertEquals(listOf("GOOGLE *GOOGLE*ONE 01M"), result.suggestedNotes)
        val today = LocalDate.now(zone)
        var expectedDay = LocalDate.of(today.year, 12, 24)
        if (expectedDay > today) expectedDay = expectedDay.minusYears(1)
        assertEquals(
            expectedDay.atTime(16, 26).atZone(zone).toInstant().toEpochMilli(),
            result.txnTimeMillis
        )
    }

    @Test
    fun wechatItemSummaryAndSuggestedNotes() {
        val result = parse(
            "微信支付",
            "账单详情",
            "晨光便利店",
            "-18.00",
            "商品说明",
            "生椰拿铁",
            "支付时间",
            "2026年12月26日 03:00:12",
            "支付方式",
            "零钱",
            "交易单号",
            txnId
        )
        assertEquals(BillChannel.WECHAT, result.channel)
        assertEquals("生椰拿铁", result.itemSummary)
        assertEquals("晨光便利店", result.merchant)
        assertEquals(listOf("生椰拿铁", "晨光便利店"), result.suggestedNotes)
    }

    @Test
    fun alipayItemSummaryAndSuggestedNotes() {
        val result = parse(
            "支付宝",
            "星湖书店",
            "-42.00",
            "商品名称：人类简史",
            "创建时间：2026/12/26 03:00",
            "付款方式：余额",
            "商家订单号：9999999999999999",
            "订单号：A2026122603000001"
        )
        assertEquals(BillChannel.ALIPAY, result.channel)
        assertEquals("人类简史", result.itemSummary)
        assertEquals("星湖书店", result.merchant)
        assertEquals(listOf("人类简史", "星湖书店"), result.suggestedNotes)
        assertTrue(result.suggestedNotes.all { it.length in 2..28 })
    }
}
