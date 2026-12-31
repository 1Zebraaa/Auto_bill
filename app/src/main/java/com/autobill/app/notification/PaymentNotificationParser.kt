package com.autobill.app.notification

import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.parseYuanToCents

data class RawNotificationInput(
    val packageName: String,
    val title: String? = null,
    val text: String? = null,
    val bigText: String? = null,
    val textLines: List<String> = emptyList(),
    val postTimeMillis: Long,
    val notificationKey: String
)

data class ParsedNotificationEvent(
    val channel: BillChannel,
    val direction: BillDirection,
    val amountCents: Long,
    val merchantHint: String,
    val rawPatternTag: String
)

object PaymentNotificationParser {
    const val WECHAT_PACKAGE = "com.tencent.mm"
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"
    const val CMB_PACKAGE = "cmb.pb"
    const val SMS_PACKAGE = "com.android.mms"

    private val wechatTitle = Regex("微信支付|WeChat Pay|Weixin Pay", RegexOption.IGNORE_CASE)
    private val wechatPrefix = Regex(
        """^(?:\[\d+条?]\s*)?(?:微信支付|WeChat\s*Pay|Weixin\s*Pay)\s*[:：]\s*""",
        RegexOption.IGNORE_CASE
    )
    private val aggregateTitle = Regex(
        """微信(?:[（(]\d+条新消息[）)])?|WeChat(?:\s*[（(]\d+\s+new\s+messages?[）)])?""",
        RegexOption.IGNORE_CASE
    )
    private val cmbName = Regex("""\b(?:China\s+Merchants\s+Bank|CMB)\b""", RegexOption.IGNORE_CASE)
    private val excluded = Regex(
        "日报|周报|月报|年报|汇总|账单提醒|[日周月年]度?账单|报告|统计|累计|合计|共计|今日共|昨日共|" +
            "收益|积分|营销|优惠券|代金券|消费券|领券|红包|返现|抽奖|活动|立减|推广|广告|" +
            "消费满|支付满|付款满|支付有礼|付款有礼|限时|可领取|立即领取|最高可得|" +
            "失败|未成功|已取消|已关闭|已撤销|待支付|待付款|待收款|待到账|请求付款|付款码|收款码|" +
            "请支付|请付款|付款请求|退款申请|申请退款|退款中|处理中|预计到账|即将到账|验证码|" +
            """\b(?:daily\s+(?:summary|report|digest)|weekly\s+(?:summary|report)|""" +
            """monthly\s+(?:summary|report|bill|statement)|annual\s+report|total\s+spent|""" +
            """verification\s+code|security\s+code|one[- ]?time\s+(?:code|passcode)|otp|""" +
            """failed|unsuccessful|cancell?ed|declined|pending\s+payment|request(?:ed)?\s+payment|""" +
            """payment\s+code|qr\s+code|coupon|voucher|promo(?:tion)?|cashback|reward|points|""" +
            """pre[- ]?auth(?:orization)?|frozen|hold|credit\s+limit|repayment\s+reminder|statement\s+ready)\b""",
        RegexOption.IGNORE_CASE
    )
    private val cmbExcluded = Regex(
        "预授权|冻结|解冻|请留意后续扣款|验证码|动态码|授权码|登录|信用额度|账单提醒|" +
            "还款提醒|自动还款提醒|积分|营销|活动|理财|收益"
    )
    private val refund = Regex("""退款|退回|冲正|\b(?:refunded|refund|reversed|chargeback)\b""", RegexOption.IGNORE_CASE)
    private val englishIncome = Regex(
        """\b(?:received(?:\s+payment|\s+transfer)?|payment\s+received|credited|deposited|sent\s+you)\b""",
        RegexOption.IGNORE_CASE
    )
    private val englishExpense = Regex(
        """\b(?:you\s+paid|paid|payment\s+(?:of|successful|completed)|spent|charged|deducted|""" +
            """debited|debit|purchase|transfer\s+sent|account\s+expense)\b""",
        RegexOption.IGNORE_CASE
    )
    private val income = Regex("收款(?!方|人|账户|商户)|到账|向你付款|向您付款")
    private val expense = Regex("已支付|成功支付|支付成功|付款(?!方|人)|消费|支出|扣款")
    private val cmbIncome = Regex("入账|收款(?!方|人|账户|商户)|转入|工资|奖金|到账")
    private val cmbExpense = Regex("完成扣款|账户支出|消费|支出|扣款|转出|代扣")
    private const val NUMBER = """(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{1,2})?"""
    private const val YUAN_PREFIX = """(?:人民币|(?<![a-z])(?:CNY|RMB))\s*[+-]?\s*($NUMBER)(?!\d|[.,]\d)"""
    private const val YUAN_SUFFIX = """(?<![\d.])(?<!\d,)[+-]?($NUMBER)\s*(?:元|(?:yuan|CNY|RMB)(?![a-z]))"""
    private val money = Regex(
        """$YUAN_PREFIX|$YUAN_SUFFIX|[¥￥]\s*[+-]?\s*($NUMBER)(?!\d|[.,]\d)""",
        RegexOption.IGNORE_CASE
    )
    private val usd = Regex("""\bUSD""", RegexOption.IGNORE_CASE)
    private val yuanPrefix = Regex(YUAN_PREFIX, RegexOption.IGNORE_CASE)
    private val yuanSuffix = Regex(YUAN_SUFFIX, RegexOption.IGNORE_CASE)
    private val merchant = Regex(
        """(?:商户(?:名称)?|商家(?:名称)?|收款方|收款人|交易对方)\s*[:：]\s*([^，,。\n\r;；¥￥]{1,60})""" +
            """|(?:向|在)([^，,。\n\r;；¥￥]{1,60}?)(?:付款|支付|消费)"""
    )
    private val cmbMerchant = Regex(
        """交易描述\s*[:：]\s*([^，,。\n\r;；¥￥]{1,80})""" +
            """|在([^，,。\n\r;；¥￥]{1,80}?)(?:完成扣款|消费|支出)"""
    )
    private val englishMerchant = Regex(
        """\b(?:merchant|payee|store|vendor)\s*[:：]\s*([^,，。\n\r;；¥￥]{1,60})""" +
            """|\b(?:paid|spent|charged|payment)\b[^,，。\n\r]{0,28}?\b(?:to|at)\s+([^,，。\n\r;；¥￥]{1,60})""",
        RegexOption.IGNORE_CASE
    )
    private val merchantStatus = Regex("""(?:\s+(?:completed|successful|successfully))+\s*[.!]?$""", RegexOption.IGNORE_CASE)

    fun isCmbSmsCandidate(input: RawNotificationInput): Boolean {
        if (input.packageName != SMS_PACKAGE) return false
        val title = input.title.orEmpty()
        if ("95555" in title || "招商银行" in title || cmbName.containsMatchIn(title)) return true
        val body = (listOfNotNull(input.bigText, input.text) + input.textLines).joinToString("\n")
        return "【招商银行】" in body || "招商银行*" in body || "95555" in body || cmbName.containsMatchIn(body)
    }

    fun parse(input: RawNotificationInput): ParsedNotificationEvent? {
        val channel = when (input.packageName) {
            WECHAT_PACKAGE -> BillChannel.WECHAT
            ALIPAY_PACKAGE -> BillChannel.ALIPAY
            CMB_PACKAGE -> BillChannel.CMB
            SMS_PACKAGE -> if (isCmbSmsCandidate(input)) BillChannel.CMB else return null
            else -> return null
        }
        val title = input.title.orEmpty().trim()
        val parts = (listOfNotNull(input.bigText, input.text) + input.textLines)
            .map(String::trim).filter(String::isNotEmpty).distinct()
        val content = when {
            channel == BillChannel.ALIPAY || channel == BillChannel.CMB ->
                (listOf(title) + parts).joinToString("\n")
            wechatTitle.matches(title) -> parts.joinToString("\n")
            wechatPrefix.containsMatchIn(title) -> (listOf(title.replaceFirst(wechatPrefix, "")) + parts)
                .joinToString("\n")
            aggregateTitle.matches(title) -> parts.asSequence().flatMap { it.lineSequence() }
                .map { it.trim() }.firstOrNull { wechatPrefix.containsMatchIn(it) }
                ?.replaceFirst(wechatPrefix, "") ?: return null
            else -> return null
        }
        if (excluded.containsMatchIn(content) ||
            (channel == BillChannel.CMB && cmbExcluded.containsMatchIn(content))
        ) return null
        val incomePattern = if (channel == BillChannel.CMB) cmbIncome else income
        val expensePattern = if (channel == BillChannel.CMB) cmbExpense else expense
        val direction = when {
            refund.containsMatchIn(content) -> BillDirection.REFUND
            incomePattern.containsMatchIn(content) || englishIncome.containsMatchIn(content) -> BillDirection.INCOME
            expensePattern.containsMatchIn(content) || englishExpense.containsMatchIn(content) -> BillDirection.EXPENSE
            else -> return null
        }
        val preferred = if (usd.containsMatchIn(content)) yuanPrefix.find(content) ?: yuanSuffix.find(content) else null
        val match = preferred ?: money.find(content) ?: return null
        val rawAmount = match.groupValues.drop(1).first { it.isNotEmpty() }
        val amount = parseYuanToCents(rawAmount) ?: return null
        if (amount <= 0) return null
        val merchantPattern = if (channel == BillChannel.CMB) cmbMerchant else merchant
        val hint = (merchantPattern.find(content) ?: englishMerchant.find(content))?.let {
            it.groupValues[1].ifEmpty { it.groupValues[2] }.substringBefore('\\').trim().replace(merchantStatus, "")
        }.orEmpty()
        return ParsedNotificationEvent(channel, direction, amount, hint, "${channel.name}_${direction.name}")
    }
}
