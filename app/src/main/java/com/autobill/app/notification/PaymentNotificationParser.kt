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

    private val wechatPrefix = Regex("""^(?:\[\d+条]\s*)?微信支付\s*[:：]\s*""")
    private val aggregateTitle = Regex("""微信(?:[（(]\d+条新消息[）)])?""")
    private val excluded = Regex(
        "日报|周报|月报|年报|汇总|账单提醒|[日周月年]度?账单|报告|统计|累计|合计|共计|今日共|昨日共|" +
            "收益|积分|营销|优惠券|代金券|消费券|领券|红包|返现|抽奖|活动|立减|推广|广告|" +
            "消费满|支付满|付款满|支付有礼|付款有礼|限时|可领取|立即领取|最高可得|" +
            "失败|未成功|已取消|已关闭|已撤销|待支付|待付款|待收款|待到账|请求付款|付款码|收款码|" +
            "请支付|请付款|付款请求|退款申请|申请退款|退款中|处理中|预计到账|即将到账|验证码"
    )
    private val cmbExcluded = Regex(
        "预授权|冻结|解冻|请留意后续扣款|验证码|动态码|授权码|登录|信用额度|账单提醒|" +
            "还款提醒|自动还款提醒|积分|营销|活动|理财|收益"
    )
    private val refund = Regex("退款|退回")
    private val income = Regex("收款(?!方|人|账户|商户)|到账|向你付款|向您付款")
    private val expense = Regex("已支付|成功支付|支付成功|付款(?!方|人)|消费|支出|扣款")
    private val cmbRefund = Regex("退款|退回|冲正")
    private val cmbIncome = Regex("入账|收款|转入|工资|奖金|到账")
    private val cmbExpense = Regex("完成扣款|账户支出|消费|支出|扣款|转出|代扣")
    private const val NUMBER = """(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{1,2})?"""
    private val money = Regex(
        """(?:[¥￥]|人民币)\s*-?($NUMBER)(?!\d|[.,]\d)|(?<![\d.])(?<!\d,)-?($NUMBER)\s*元"""
    )
    private val merchant = Regex(
        """(?:商户(?:名称)?|商家(?:名称)?|收款方|收款人|交易对方)\s*[:：]\s*([^，,。\n\r;；¥￥]{1,60})""" +
            """|(?:向|在)([^，,。\n\r;；¥￥]{1,60}?)(?:付款|支付|消费)"""
    )
    private val cmbMerchant = Regex(
        """交易描述\s*[:：]\s*([^，,。\n\r;；¥￥]{1,80})""" +
            """|在([^，,。\n\r;；¥￥]{1,80}?)(?:完成扣款|消费|支出)"""
    )

    fun isCmbSmsCandidate(input: RawNotificationInput): Boolean {
        if (input.packageName != SMS_PACKAGE) return false
        val title = input.title.orEmpty()
        if ("95555" in title || "招商银行" in title) return true
        val body = (listOfNotNull(input.bigText, input.text) + input.textLines).joinToString("\n")
        return "【招商银行】" in body || "招商银行*" in body || "95555" in body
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
            title == "微信支付" -> parts.joinToString("\n")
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
        val direction = if (channel == BillChannel.CMB) {
            when {
                cmbRefund.containsMatchIn(content) -> BillDirection.REFUND
                cmbIncome.containsMatchIn(content) -> BillDirection.INCOME
                cmbExpense.containsMatchIn(content) -> BillDirection.EXPENSE
                else -> return null
            }
        } else {
            when {
                refund.containsMatchIn(content) -> BillDirection.REFUND
                income.containsMatchIn(content) -> BillDirection.INCOME
                expense.containsMatchIn(content) -> BillDirection.EXPENSE
                else -> return null
            }
        }
        val match = money.find(content) ?: return null
        val rawAmount = match.groupValues[1].ifEmpty { match.groupValues[2] }.trimStart('+', '-')
        val amount = parseYuanToCents(rawAmount) ?: return null
        if (amount <= 0) return null
        val hint = if (channel == BillChannel.CMB) {
            cmbMerchant.find(content)?.let {
                it.groupValues[1].ifEmpty { it.groupValues[2] }.trim().substringBefore('\\').trim()
            }.orEmpty()
        } else {
            merchant.find(content)?.let {
                it.groupValues[1].ifEmpty { it.groupValues[2] }.trim()
            }.orEmpty()
        }
        return ParsedNotificationEvent(channel, direction, amount, hint, "${channel.name}_${direction.name}")
    }
}
