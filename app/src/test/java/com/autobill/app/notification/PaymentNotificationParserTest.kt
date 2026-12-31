package com.autobill.app.notification

import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentNotificationParserTest {
    private val wechat = RawNotificationInput(
        packageName = "com.tencent.mm", title = "微信支付", text = "已支付¥2.50",
        postTimeMillis = 1L, notificationKey = "test"
    )
    private val alipay = wechat.copy(packageName = "com.eg.android.AlipayGphone", title = "支付宝")
    private val cmbSms = RawNotificationInput(
        packageName = "com.android.mms",
        title = "95555",
        text = "【招商银行】您账户1234于12月24日16:26在GOOGLE *GOOGLE*ONE 01M完成扣款人民币143.84元",
        postTimeMillis = 1L,
        notificationKey = "cmb-sms"
    )

    @Test
    fun wechatPaymentAndAggregate() {
        val payment = requireNotNull(PaymentNotificationParser.parse(wechat))
        assertEquals(BillChannel.WECHAT, payment.channel)
        assertEquals(BillDirection.EXPENSE, payment.direction)
        assertEquals(250L, payment.amountCents)
        val withMerchant = wechat.copy(text = "付款¥2.50,商户：早餐店")
        assertEquals("早餐店", PaymentNotificationParser.parse(withMerchant)?.merchantHint)
        val group = wechat.copy(title = "微信", text = null, textLines = listOf("好友：已支付¥90", "微信支付：收款到账3元"))
        val receipt = requireNotNull(PaymentNotificationParser.parse(group))
        assertEquals(BillDirection.INCOME, receipt.direction)
        assertEquals(300L, receipt.amountCents)
        assertEquals(BillDirection.REFUND, PaymentNotificationParser.parse(wechat.copy(text = "退款到账￥2.50"))?.direction)
    }

    @Test
    fun englishWechatPaymentAndAggregateRequirePaymentSender() {
        val paid = wechat.copy(title = "WeChat Pay", text = "You paid ¥2.50 to Paper Cafe completed")
        val event = requireNotNull(PaymentNotificationParser.parse(paid))
        assertEquals(BillChannel.WECHAT, event.channel)
        assertEquals(BillDirection.EXPENSE, event.direction)
        assertEquals(250L, event.amountCents)
        assertEquals("Paper Cafe", event.merchantHint)
        val aggregate = paid.copy(
            title = "WeChat (2 new messages)", text = null,
            textLines = listOf("Friend: Paid ¥90", "[2] WEIXIN PAY: Payment received 3 yuan")
        )
        val received = requireNotNull(PaymentNotificationParser.parse(aggregate))
        assertEquals(BillDirection.INCOME, received.direction)
        assertEquals(300L, received.amountCents)
        assertEquals(250L, PaymentNotificationParser.parse(paid.copy(title = "[1条] WeChat Pay："))?.amountCents)
        for (title in listOf("Friend", "Study group", "WeChat Pay Helper", "WeChat (1 new message)")) {
            assertNull(PaymentNotificationParser.parse(paid.copy(title = title, text = "Paid ¥2.50")))
        }
    }

    @Test
    fun englishAlipayAmountsDirectionsAndExclusions() {
        val input = alipay.copy(title = "Alipay", text = "Payment of CNY 1,024.05, Merchant: Sample Shop")
        val paid = requireNotNull(PaymentNotificationParser.parse(input))
        assertEquals(102405L, paid.amountCents)
        assertEquals(BillDirection.EXPENSE, paid.direction)
        assertEquals("Sample Shop", paid.merchantHint)
        val received = PaymentNotificationParser.parse(input.copy(text = "Received transfer 12.3 RMB"))
        assertEquals(BillDirection.INCOME, received?.direction)
        assertEquals(1230L, received?.amountCents)
        val refund = PaymentNotificationParser.parse(input.copy(text = "Refund credited 8 CNY"))
        assertEquals(BillDirection.REFUND, refund?.direction)
        assertEquals(800L, refund?.amountCents)
        for (text in listOf(
            "Weekly report: Spent 90 yuan", "PROMOTION: Paid CNY 5", "Payment failed: charged RMB 7",
            "Daily Summary: You paid ¥8", "Coupon: purchase 10 CNY", "Paid CNY 2.509"
        )) {
            assertNull(PaymentNotificationParser.parse(input.copy(text = text)))
        }
    }

    @Test
    fun englishCmbDebitUsesYuanAndRejectsHoldsAndCodes() {
        val sms = cmbSms.copy(
            title = "China Merchants Bank", text = "Charged USD 20.00 (RMB 143.84) at Example Store"
        )
        val debit = requireNotNull(PaymentNotificationParser.parse(sms))
        assertEquals("CMB_EXPENSE", debit.rawPatternTag)
        assertEquals(14384L, debit.amountCents)
        assertEquals("Example Store", debit.merchantHint)
        val card = sms.copy(title = "Messages", text = "[cmb] Account debited 143.84 CNY")
        assertTrue(PaymentNotificationParser.isCmbSmsCandidate(card))
        assertEquals(14384L, PaymentNotificationParser.parse(card)?.amountCents)
        val app = sms.copy(packageName = "cmb.pb", text = "Account expense -143.84元, Vendor: Demo Market")
        assertEquals("Demo Market", PaymentNotificationParser.parse(app)?.merchantHint)
        for (text in listOf("Pre-authorization: charged CNY 4", "OTP for purchase 8 yuan", "Debit hold RMB 9")) {
            assertNull(PaymentNotificationParser.parse(sms.copy(text = text)))
        }
        for (title in listOf("Friend", "Courier", "Mobile Carrier", "ACMBX")) {
            assertNull(PaymentNotificationParser.parse(sms.copy(title = title)))
        }
    }

    @Test
    fun alipayDirectionsAndExactCents() {
        val payment = requireNotNull(PaymentNotificationParser.parse(alipay.copy(title = "支付成功", text = "1,024.05元")))
        assertEquals(BillChannel.ALIPAY, payment.channel)
        assertEquals(BillDirection.EXPENSE, payment.direction)
        assertEquals(102405L, payment.amountCents)
        assertEquals(BillDirection.INCOME, PaymentNotificationParser.parse(alipay.copy(text = "收款到账12.3元"))?.direction)
        assertEquals(BillDirection.REFUND, PaymentNotificationParser.parse(alipay.copy(text = "已退回¥8"))?.direction)
    }

    @Test
    fun rejectsChatsPromotionsSummariesAndInvalidAmounts() {
        for (title in listOf("小王", "同学群", "微信支付助手")) {
            assertNull(PaymentNotificationParser.parse(wechat.copy(title = title)))
        }
        assertNull(PaymentNotificationParser.parse(wechat.copy(packageName = "other.app")))
        for (text in listOf("支付周报：消费100元", "积分活动：消费满10元", "付款失败¥5", "已支付¥2.509")) {
            assertNull(PaymentNotificationParser.parse(wechat.copy(text = text)))
        }
        for (text in listOf("账单汇总：支出80元", "月度账单支出80元", "收益到账1元", "付款领券满10元", "支付满5元有礼", "待付款¥3.00")) {
            assertNull(PaymentNotificationParser.parse(alipay.copy(text = text)))
        }
    }

    @Test
    fun cmbStandardSmsDebitIncomeRefund() {
        val debit = requireNotNull(PaymentNotificationParser.parse(cmbSms))
        assertEquals(BillChannel.CMB, debit.channel)
        assertEquals(BillDirection.EXPENSE, debit.direction)
        assertEquals(14384L, debit.amountCents)
        assertEquals("GOOGLE *GOOGLE*ONE 01M", debit.merchantHint)
        assertEquals("CMB_EXPENSE", debit.rawPatternTag)

        val income = requireNotNull(
            PaymentNotificationParser.parse(
                cmbSms.copy(text = "【招商银行】您账户1234于12月24日入账人民币800.00元")
            )
        )
        assertEquals(BillDirection.INCOME, income.direction)
        assertEquals(80000L, income.amountCents)

        val refund = requireNotNull(
            PaymentNotificationParser.parse(
                cmbSms.copy(text = "【招商银行】您账户1234于12月24日退款人民币12.5元")
            )
        )
        assertEquals(BillDirection.REFUND, refund.direction)
        assertEquals(1250L, refund.amountCents)
    }

    @Test
    fun cmbHyperOsCardCleansBackslashMerchant() {
        val card = cmbSms.copy(
            title = "招商银行",
            text = null,
            bigText = "账户支出 -143.84元 招商银行*1234 12月24日 16:26 " +
                "在GOOGLE *GOOGLE*ONE 01M\\1600 AMPHITHEATRE完成扣款"
        )
        val parsed = requireNotNull(PaymentNotificationParser.parse(card))
        assertEquals(BillChannel.CMB, parsed.channel)
        assertEquals(BillDirection.EXPENSE, parsed.direction)
        assertEquals(14384L, parsed.amountCents)
        assertEquals("GOOGLE *GOOGLE*ONE 01M", parsed.merchantHint)
        assertTrue(PaymentNotificationParser.isCmbSmsCandidate(card))
        val bodyOnly = card.copy(title = "通知")
        assertTrue(PaymentNotificationParser.isCmbSmsCandidate(bodyOnly))
    }

    @Test
    fun cmbRejectsPreauthFreezeAndVerificationSms() {
        for (text in listOf(
            "【招商银行】您账户1234于12月24日16:26预授权冻结人民币143.84元",
            "【招商银行】您账户1234有一笔143.84元交易请留意后续扣款",
            "【招商银行】验证码123456，您正在办理业务，请勿泄露"
        )) {
            assertNull(PaymentNotificationParser.parse(cmbSms.copy(text = text)))
        }
    }

    @Test
    fun cmbSmsRejectsOrdinaryPersonalCourierAndCarrierText() {
        val ordinary = cmbSms.copy(title = "小王", text = "明天记得转我143.84元")
        val courier = cmbSms.copy(title = "快递", text = "您的快递已到驿站，取件码1234，支出0元")
        val carrier = cmbSms.copy(title = "10086", text = "【中国移动】您本月消费58元，余额20元")
        for (input in listOf(ordinary, courier, carrier)) {
            assertFalse(PaymentNotificationParser.isCmbSmsCandidate(input))
            assertNull(PaymentNotificationParser.parse(input))
        }
    }

    @Test
    fun cmbAppDebitNotification() {
        val app = RawNotificationInput(
            packageName = "cmb.pb",
            title = "招商银行",
            text = "账户支出 -143.84元 在GOOGLE *GOOGLE*ONE 01M完成扣款",
            postTimeMillis = 1L,
            notificationKey = "cmb-app"
        )
        val parsed = requireNotNull(PaymentNotificationParser.parse(app))
        assertEquals(BillChannel.CMB, parsed.channel)
        assertEquals(BillDirection.EXPENSE, parsed.direction)
        assertEquals(14384L, parsed.amountCents)
        assertEquals("GOOGLE *GOOGLE*ONE 01M", parsed.merchantHint)
        assertFalse(PaymentNotificationParser.isCmbSmsCandidate(app))
    }
}
