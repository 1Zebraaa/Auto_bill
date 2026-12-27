package com.autobill.app.ocr

import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.parseYuanToCents
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

object ReceiptOcrParser {
    private val summary = Regex("每日记账|昨日(?:共)?支出|支出汇总|本周消费|今日(?:共)?支出")
    private val detail = Regex("交易单号|支付时间|创建时间|(?<!商家)订单号")
    private val date = Regex("""(20\d{2})[年/-](\d{1,2})[月/-](\d{1,2})日?""")
    private val shortDate = Regex("""\d{1,2}月\d{1,2}日""")
    private val timestamp = Regex(date.pattern + """\s*(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val shortTimestamp = Regex("""(\d{1,2})月(\d{1,2})日\s*(\d{1,2}):(\d{2})(?::(\d{2}))?""")
    private val money = Regex(
        """(?:(?:支出金额|交易金额|付款金额|支付金额|实付金额|订单金额|账户支出|金额|实付款|实付|收入|支出|退款金额):?)?""" +
            """(?:[+-]?¥|[¥￥][+-]?|[+-])?(\d{1,12}(?:\.\d{1,2})?)元?"""
    )
    private val inlineMoney = Regex(
        """(?:[¥￥]|人民币)\s*([+-]?\d{1,12}(?:\.\d{1,2})?)""" +
            """|(?<![\d.])(?<!\d,)([+-]?\d{1,12}(?:\.\d{1,2})?)\s*元"""
    )
    private val amountLike = Regex("""[¥￥]\s*\d|\d[\d,]*(?:\.\d{1,2})?\s*元""")
    private val fields = Regex(
        "^(支付时间|创建时间|支付方式|付款方式|当前状态|交易单号|商户单号|商家订单号|订单号|" +
            "账单分类|收款方|商户全称|商品说明|商品名称|商品|订单商品|交易描述|交易时间|交易状态|" +
            "备注|交易类型|支出金额|实付款|实付金额|付款金额|支付金额|交易金额|订单金额|退款金额|实付|金额|账户信息)"
    )
    private val navigation = Regex(
        """账单详情|交易详情|全部账单|微信支付|支付宝|招商银行|掌上生活|95555|返回|更多|""" +
            """中国移动|中国电信|中国联通|[45]G|Wi-?Fi|\d{1,3}%|\d{1,2}:\d{2}""",
        RegexOption.IGNORE_CASE
    )
    private val noteShell = Regex(
        "查看应用|支付成功|交易成功|付款成功|退款成功|账户支出|账户收入|账户信息|完成扣款|" +
            "招商银行|掌上生活|95555|收入|支出"
    )
    private val transactionShell = Regex("""在([^，,。\n\r;；¥￥]{1,80}?)(?:完成扣款|消费|支出)""")
    private val longCode = Regex("""[A-Za-z0-9-]{16,}""")
    private val refund = Regex("已全额退款|已退款|退款成功|退款入账")
    internal const val WEEKLY_NOTE = "本周消费为周汇总，请按周核对"

    fun parse(lines: List<OcrLine>, zoneId: ZoneId = ZoneId.systemDefault()): ParsedReceipt {
        val rows = lines.map {
            it.text.trim().replace('：', ':').replace('￥', '¥').replace('−', '-')
                .replace('－', '-').replace('＋', '+').replace('，', ',')
        }.filter { it.isNotEmpty() }
        val compact = rows.map { it.filterNot(Char::isWhitespace) }
        val text = compact.joinToString("\n")
        val channel = when {
            "支付宝" in text -> BillChannel.ALIPAY
            "微信支付" in text -> BillChannel.WECHAT
            "招商银行" in text || "95555" in text || "掌上生活" in text ||
                ("账户支出" in text && "完成扣款" in text) -> BillChannel.CMB
            Regex("创建时间|订单号|付款方式|账单分类").containsMatchIn(text) -> BillChannel.ALIPAY
            Regex("支付时间|交易单号|商户单号|支付方式|当前状态").containsMatchIn(text) -> BillChannel.WECHAT
            else -> null
        }
        if (summary.containsMatchIn(text) && !detail.containsMatchIn(text)) {
            return parseSummary(text, channel, zoneId)
        }

        val idPart = Regex("[A-Za-z0-9]+")
        val idField = Regex("^(交易单号|商户单号|商家订单号|订单号)")
        val amount = compact.mapIndexedNotNull { index, row ->
            val normalized = row.replace(",", "")
            val full = money.matchEntire(normalized)
            val number = full?.groupValues?.get(1)
                ?: inlineMoney.find(normalized)?.let {
                    it.groupValues[1].ifEmpty { it.groupValues[2] }.trimStart('+', '-')
                }
                ?: return@mapIndexedNotNull null
            if (full != null && normalized == number && '.' !in number) {
                val label = compact.take(index).lastOrNull { !idPart.matches(it) }
                if (number.length > 6 || (label != null && idField.containsMatchIn(label))) {
                    return@mapIndexedNotNull null
                }
            }
            val score = when {
                row.any { it in "+-¥" } || number.substringAfter('.', "").length == 2 -> 3
                row != number -> 2
                else -> 1
            }
            Triple(index, number, score)
        }.maxByOrNull { it.third }
        val cents = amount?.second?.let(::parseYuanToCents)
        val amountIndex = amount?.first
        val amountRow = amount?.let { (index, _, _) ->
            val sign = compact.getOrNull(index - 1)?.takeIf { it == "+" || it == "-" }
            sign.orEmpty() + compact[index]
        }.orEmpty()
        val refunded = refund.containsMatchIn(text)
        val direction = when {
            refunded || amountRow.startsWith("退款") -> BillDirection.REFUND
            '+' in amountRow || ("-" !in amountRow && ("收入" in text || "收款成功" in text)) -> BillDirection.INCOME
            else -> BillDirection.EXPENSE
        }

        fun field(labels: String): String? {
            val pattern = Regex("^($labels):?")
            for ((index, row) in rows.withIndex()) {
                val label = pattern.find(row) ?: continue
                val value = row.drop(label.value.length).trim().trimStart(':').trim()
                    .ifEmpty { rows.getOrNull(index + 1).orEmpty() }
                if (value.isNotEmpty() && !fields.containsMatchIn(value)) return value
            }
            return null
        }

        val paymentMethod = field("支付方式|付款方式").orEmpty()
        val shellMerchant = rows.asSequence()
            .mapNotNull { transactionShell.find(it)?.groupValues?.get(1) }
            .map(::cleanSummary)
            .firstOrNull { it.isNotEmpty() }
        val itemSummary = listOf("商品说明", "商品名称", "商品", "订单商品", "交易描述", "备注")
            .asSequence()
            .mapNotNull { field(it)?.let(::cleanSummary) }
            .firstOrNull { it.isNotEmpty() }
            ?: shellMerchant.orEmpty()
        val title = amount?.let { (index, _, _) ->
            rows.take(index).lastOrNull { row ->
                !fields.containsMatchIn(row) && !navigation.containsMatchIn(row) &&
                    !noteShell.containsMatchIn(row) && !refund.containsMatchIn(row) &&
                    row.any(Char::isLetter) &&
                    row !in listOf("收入", "支出", "支付成功", "交易成功", "付款成功")
            }
        }
        val merchant = field("收款方|商户全称")
            ?: shellMerchant
            ?: title
            ?: field("商品说明|商品名称|商品|订单商品").orEmpty()
        val timeText = rows.joinToString("\n")
        val labeled = Regex(
            "(支付时间|创建时间|交易时间)\\s*:?\\s*(?:${timestamp.pattern}|${shortTimestamp.pattern})"
        ).find(timeText)?.value
        val timeSource = labeled ?: timeText
        val time = timestamp.find(timeSource)?.let {
            val parts = it.groupValues
            val hour = parts[4].toInt()
            val minute = parts[5].toInt()
            val second = parts[6].ifEmpty { "0" }.toInt()
            if (hour > 23 || minute > 59 || second > 59) return@let null
            localDate(it)?.atTime(hour, minute, second)?.atZone(zoneId)?.toInstant()?.toEpochMilli()
        } ?: shortTimestamp.find(timeSource)?.let { shortTimeMillis(it, zoneId) }
        val notes = linkedSetOf<String>()
        fun addNote(raw: String?) {
            val value = raw?.trim().orEmpty()
            if (value.length < 2 || notes.size >= 4) return
            notes += value.take(28)
        }
        addNote(itemSummary)
        if (merchant.isNotBlank() && merchant != itemSummary) addNote(merchant)
        for ((index, row) in rows.withIndex()) {
            if (notes.size >= 4) break
            if (index == amountIndex || row == paymentMethod) continue
            if (!row.any(Char::isLetter)) continue
            if (fields.containsMatchIn(row) || navigation.containsMatchIn(row)) continue
            if (noteShell.containsMatchIn(row) || refund.containsMatchIn(row)) continue
            if (date.containsMatchIn(row) || shortDate.containsMatchIn(row)) continue
            if (money.matchEntire(compact[index].replace(",", "")) != null) continue
            if (amountLike.containsMatchIn(row) || longCode.matches(compact[index])) continue
            if (row.length > 28) continue
            addNote(row)
        }
        val idLabel = if (channel == BillChannel.ALIPAY) "订单号" else "交易单号"
        val idIndex = compact.indexOfFirst { it.startsWith(idLabel) }
        val id = if (idIndex < 0) null else {
            val first = compact[idIndex].removePrefix(idLabel).trimStart(':')
            val continuation = compact.drop(idIndex + 1).takeWhile { idPart.matches(it) }
            (first + continuation.joinToString("")).takeIf { it.matches(Regex("[A-Za-z0-9]{16,40}")) }
        }
        val kind = if (detail.containsMatchIn(text) || (channel != null && cents != null) ||
            (cents != null && time != null) || refunded) OcrImportKind.SINGLE_RECEIPT else OcrImportKind.UNKNOWN
        val warnings = buildList {
            if (kind == OcrImportKind.UNKNOWN) add("未能确认截图为单笔账单")
            if (channel == null) add("请确认支付渠道")
            if (cents == null) add("未识别到交易金额")
            if (time == null) add("未识别到完整交易时间，请确认交易日期")
            if (merchant.isBlank()) add("未识别到商户名称")
            if (id == null) add("未识别到完整交易单号")
        }
        return ParsedReceipt(
            kind, channel, direction, cents, merchant, time, id,
            paymentMethod, refunded, warnings = warnings,
            itemSummary = itemSummary, suggestedNotes = notes.toList()
        )
    }

    private fun cleanSummary(raw: String): String {
        val trimmed = raw.trim().trim('，', ',', '。', '.')
        val unframed = transactionShell.find(trimmed)?.groupValues?.get(1)?.trim() ?: trimmed
        val noAddress = unframed.substringBefore('\\').trim()
        val cleaned = if (unframed.contains('\\') || trimmed.endsWith("完成扣款")) {
            noAddress.removePrefix("在").trim()
        } else {
            noAddress
        }
        if (cleaned.isEmpty() || longCode.matches(cleaned)) return ""
        return cleaned
    }

    private fun shortTimeMillis(match: MatchResult, zoneId: ZoneId): Long? {
        val parts = match.groupValues
        val month = parts[1].toInt()
        val dayOfMonth = parts[2].toInt()
        val hour = parts[3].toInt()
        val minute = parts[4].toInt()
        val second = parts[5].ifEmpty { "0" }.toInt()
        if (month !in 1..12 || hour > 23 || minute > 59 || second > 59) return null
        val today = LocalDate.now(zoneId)
        val yearMonth = YearMonth.of(today.year, month)
        if (!yearMonth.isValidDay(dayOfMonth)) return null
        val day = yearMonth.atDay(dayOfMonth).let { if (it > today) it.minusYears(1) else it }
        return day.atTime(hour, minute, second).atZone(zoneId).toInstant().toEpochMilli()
    }

    private fun localDate(match: MatchResult): LocalDate? {
        val (year, month, day) = match.destructured
        if (month.toInt() !in 1..12) return null
        val ym = YearMonth.of(year.toInt(), month.toInt())
        return if (ym.isValidDay(day.toInt())) ym.atDay(day.toInt()) else null
    }

    private fun parseSummary(text: String, channel: BillChannel?, zoneId: ZoneId): ParsedReceipt {
        val countPattern = Regex("""(\d+)笔""")
        val count = countPattern.find(text)?.groupValues?.get(1)?.toIntOrNull()
        val values = text.replace(countPattern, "").replace(date, "").replace(",", "")
        val total = Regex("""(?:昨日|今日)?(?:共支出|支出汇总|支出|本周消费|合计|总额)[：:共为\s¥元()（）]*([0-9]+(?:\.\d{1,2})?)""")
            .find(values) ?: Regex("""¥(\d+(?:\.\d{1,2})?)|(\d+\.\d{2})|(\d+)元""").find(values)
        val cents = total?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.let(::parseYuanToCents)
        val today = LocalDate.now(zoneId)
        val day = date.find(text)?.let(::localDate) ?: if ("昨日" in text) today.minusDays(1) else today
        val weekly = "本周消费" in text
        val warnings = buildList {
            if (weekly) add(WEEKLY_NOTE)
            if (cents == null) add("未识别到汇总金额")
            if (!weekly && "昨日" !in text && "今日" !in text && !date.containsMatchIn(text)) {
                add("汇总日期不明确，暂按今日核对")
            }
        }
        // 汇总卡仅用本地零点传递核对日期，单笔金额和单号始终留空。
        return ParsedReceipt(
            OcrImportKind.SUMMARY_ONLY, channel, BillDirection.EXPENSE, null, "",
            if (weekly) null else day.atStartOfDay(zoneId).toInstant().toEpochMilli(),
            null, "", false, cents, count, warnings
        )
    }
}
