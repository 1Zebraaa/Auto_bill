package com.autobill.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillDirection
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.BillSummaryStats
import com.autobill.app.data.TimeSource
import com.autobill.app.ui.Tab
import com.autobill.app.ui.stamp
import com.autobill.app.ui.theme.AlipayBlue
import com.autobill.app.ui.theme.CmbRed
import com.autobill.app.ui.theme.ManualOrange
import com.autobill.app.ui.theme.WeChatGreen
import com.autobill.app.ui.theme.tone
import java.math.BigDecimal
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun CungenAmountText(
    cents: Long, modifier: Modifier = Modifier, sign: String = "",
    size: Int = 24, color: Color = MaterialTheme.colorScheme.onSurface
) {
    val value = String.format(Locale.US, "%,.2f", BigDecimal.valueOf(cents, 2).abs())
    val prefix = if (cents < 0) "-" else sign
    Text(
        buildAnnotatedString {
            append("$prefix¥${value.substringBefore('.')}")
            withStyle(SpanStyle(fontSize = (size * 0.66f).sp)) { append(".${value.substringAfter('.')}") }
        },
        modifier, color = color, fontWeight = FontWeight.ExtraBold, fontSize = size.sp,
        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum", lineHeight = (size + 6).sp),
        maxLines = 1, softWrap = false
    )
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 18.sp)
}

@Composable
fun ChannelMark(channel: BillChannel) {
    val base = when (channel) {
        BillChannel.WECHAT -> tone(0xFFE9F8EF, 0xFF183C32)
        BillChannel.ALIPAY -> tone(0xFFE8F2FF, 0xFF172F50)
        BillChannel.CMB -> tone(0xFFFDECEC, 0xFF3E1C20)
        BillChannel.MANUAL -> tone(0xFFFFF3E0, 0xFF402F21)
    }
    Box(Modifier.size(36.dp).background(base, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        when (channel) {
            BillChannel.MANUAL -> Icon(Icons.Outlined.Edit, channel.label, Modifier.size(21.dp), tint = ManualOrange)
            BillChannel.ALIPAY -> Text("支", fontWeight = FontWeight.Black, color = AlipayBlue, fontSize = 21.sp)
            BillChannel.CMB -> Icon(
                Icons.Outlined.AccountBalance, channel.label, Modifier.size(22.dp),
                tint = if (isSystemInDarkTheme()) Color(0xFFFF9A9E) else CmbRed
            )
            BillChannel.WECHAT -> Canvas(Modifier.size(25.dp)) {
                scale(size.width / 25f, pivot = Offset.Zero) {
                    drawOval(WeChatGreen, Offset(0f, 2f), Size(18f, 15f))
                    drawPath(Path().apply {
                        moveTo(4f, 14f)
                        lineTo(3f, 18f)
                        lineTo(8f, 15f)
                        close()
                    }, WeChatGreen)
                    for (x in listOf(6f, 12f)) drawCircle(Color.White, 1.15f, Offset(x, 8f))
                    drawOval(base, Offset(9f, 8f), Size(17f, 15f))
                    drawOval(WeChatGreen, Offset(10f, 9f), Size(15f, 13f))
                    drawPath(Path().apply {
                        moveTo(18f, 20f)
                        lineTo(23f, 23f)
                        lineTo(22f, 19f)
                        close()
                    }, WeChatGreen)
                    for (x in listOf(15f, 20f)) drawCircle(Color.White, 1f, Offset(x, 14f))
                }
            }
        }
    }
}

@Composable
fun TicketStubCard(
    bill: BillRecordEntity, onClick: () -> Unit,
    footer: (@Composable ColumnScope.() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val ignored = bill.statusEnum == BillStatus.IGNORED
    val review = bill.hasConflict || bill.statusEnum == BillStatus.CANDIDATE
    val pending = bill.statusEnum == BillStatus.PENDING
    val expense = bill.directionEnum == BillDirection.EXPENSE
    val (tint, ink) = when {
        ignored -> tone(0xFFECEEF3, 0xFF30343E) to colors.onSurfaceVariant
        review -> tone(0xFFFDECEC, 0xFF49282F) to colors.error
        !expense -> tone(0xFFEAF3FF, 0xFF1B3353) to colors.primary
        pending -> tone(0xFFFFF3DF, 0xFF403120) to tone(0xFFA45A0D, 0xFFFFC57D)
        else -> tone(0xFFEBF7F0, 0xFF193830) to tone(0xFF227755, 0xFF81DCB5)
    }
    val source = when (bill.timeSourceEnum) {
        TimeSource.NOTIFICATION_POSTED -> "通知"
        TimeSource.IMPORT_TIME -> "导入"
        TimeSource.TRANSACTION_ACTUAL -> "交易"
    }
    val seam = 0.68f
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(colors.surface)) {
        Box(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
            Canvas(Modifier.matchParentSize()) {
                val x = size.width * seam
                drawRect(tint, Offset(x, 0f), Size(size.width - x, size.height))
                val r = 6.dp.toPx()
                val dash = 3.dp.toPx()
                drawLine(
                    ink.copy(alpha = 0.35f), Offset(x, r), Offset(x, size.height - r), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash))
                )
                drawCircle(colors.surfaceVariant, r, Offset(x, 0f))
                drawCircle(colors.surfaceVariant, r, Offset(x, size.height))
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 17.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(seam).padding(start = 12.dp, end = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChannelMark(bill.channelEnum)
                    Spacer(Modifier.width(9.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            bill.purpose.ifBlank { "待补用途" }, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            listOf(bill.channelEnum.label, bill.merchant).filter(String::isNotBlank).joinToString(" · "),
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${bill.txnTimeMillis.stamp()} · $source", fontSize = 11.sp,
                            lineHeight = 15.sp, color = colors.onSurfaceVariant, maxLines = 1
                        )
                    }
                }
                Column(
                    Modifier.weight(1f - seam).padding(start = 12.dp, end = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val digits = bill.amountCents.toString().length
                    CungenAmountText(
                        bill.amountCents, Modifier.horizontalScroll(rememberScrollState()),
                        if (expense) "-" else "+", (24 - digits).coerceIn(13, 19), ink
                    )
                    Text(bill.directionEnum.label, color = ink, fontSize = 11.sp, lineHeight = 15.sp)
                    Text(
                        if (bill.hasConflict && !ignored) "金额冲突" else bill.statusEnum.label,
                        color = ink, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp
                    )
                }
            }
            if (!ignored && (pending || review)) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth(seam), contentAlignment = Alignment.CenterEnd) {
                        val stamp = ink.copy(alpha = 0.62f)
                        Box(
                            Modifier.offset(x = 12.dp).rotate(-16f).size(25.dp).background(colors.surface, CircleShape)
                                .border(1.dp, stamp, CircleShape).padding(2.dp)
                                .border(0.5.dp, stamp, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                when {
                                    bill.hasConflict -> "核"
                                    review -> "审"
                                    else -> "补"
                                },
                                color = stamp, fontWeight = FontWeight.Bold, fontSize = 11.sp, lineHeight = 14.sp
                            )
                        }
                    }
                }
            }
        }
        if (footer != null) {
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = colors.outlineVariant)
            footer()
        }
    }
}

@Composable
fun StubProgressTicket(stats: BillSummaryStats) {
    val ratio = if (stats.expenseCents == 0L) 0f else stats.completedExpenseCents.toFloat() / stats.expenseCents
    val progress by animateFloatAsState(ratio, label = "用途进度")
    val colors = MaterialTheme.colorScheme
    val fill = tone(0xFFE2E6F9, 0xFF303D63)
    val stripe = tone(0xFFEDEFF6, 0xFF2C323F)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surface)) {
        Canvas(Modifier.matchParentSize()) {
            val x = size.width * progress
            drawRect(fill, size = Size(x, size.height))
            clipRect(left = x) {
                var left = x - size.height
                while (left < size.width) {
                    drawLine(stripe, Offset(left, size.height), Offset(left + size.height, 0f), 2.dp.toPx())
                    left += 9.dp.toPx()
                }
            }
            for (edge in listOf(0f, size.width)) drawCircle(colors.surfaceVariant, 7.dp.toPx(), Offset(edge, center.y))
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 17.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("今日支出", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    "用途完成 ${(ratio * 100).roundToInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    color = colors.primary, modifier = Modifier.background(colors.surface.copy(0.85f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Row {
                Column(Modifier.weight(1f)) {
                    Hint("已补用途 · ${stats.completedCount} 笔")
                    CungenAmountText(stats.completedExpenseCents, Modifier.horizontalScroll(rememberScrollState()))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    Hint("待补用途 · ${stats.pendingCount} 笔")
                    CungenAmountText(stats.pendingExpenseCents, Modifier.horizontalScroll(rememberScrollState()))
                }
            }
        }
    }
}

@Composable
fun CungenFloatingBottomBar(tab: Tab, count: Int, onSelect: (Tab) -> Unit, onAdd: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val glass = Brush.verticalGradient(listOf(colors.surface.copy(0.98f), colors.surface.copy(0.91f)))
    val rim = tone(0xFFFFFFFF, 0x40FFFFFF)
    val capsule = RoundedCornerShape(32.dp)
    Row(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.weight(1f).shadow(10.dp, capsule).background(glass, capsule)
                .border(1.dp, rim, capsule).padding(5.dp)
        ) {
            for (item in Tab.entries) {
                val active = item == tab
                val bg by animateColorAsState(
                    if (active) colors.primaryContainer else Color.Transparent, label = "导航"
                )
                val ink = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
                val icon = when (item) {
                    Tab.PENDING -> Icons.AutoMirrored.Outlined.FactCheck
                    Tab.LEDGER -> Icons.AutoMirrored.Outlined.ReceiptLong
                    Tab.IMPORT -> Icons.Outlined.AddPhotoAlternate
                    Tab.SETTINGS -> Icons.Outlined.Settings
                }
                Box(
                    Modifier.weight(1f).height(54.dp).clip(capsule).background(bg).clickable { onSelect(item) },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(icon, null, Modifier.size(22.dp), tint = ink)
                        Text(item.label, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, color = ink)
                    }
                    if (item == Tab.PENDING && count > 0) {
                        Text(
                            if (count > 99) "99+" else count.toString(),
                            Modifier.align(Alignment.TopEnd).padding(end = 3.dp, top = 2.dp)
                                .background(Color(0xFFE56648), CircleShape).padding(horizontal = 4.dp, vertical = 1.dp),
                            color = Color.White, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
        Box(
            Modifier.size(56.dp).shadow(10.dp, CircleShape).background(glass, CircleShape)
                .border(1.dp, rim, CircleShape).clip(CircleShape).clickable(onClick = onAdd),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Outlined.Add, "记一笔", Modifier.size(29.dp), tint = colors.primary) }
    }
}

@Composable
fun CungenSettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title, Modifier.padding(start = 5.dp), fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surface),
            content = content
        )
    }
}

@Composable
fun SettingsRow(
    icon: ImageVector, title: String, detail: String, value: String = "", divider: Boolean = true,
    trailing: (@Composable RowScope.() -> Unit)? = null, onClick: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = colors.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Hint(detail)
        }
        if (value.isNotEmpty()) Text(value, fontSize = 13.sp, color = colors.primary)
        if (trailing != null) trailing()
        else if (onClick != null) Icon(Icons.Outlined.ChevronRight, null, Modifier.size(17.dp), tint = colors.outline)
    }
    if (divider) HorizontalDivider(Modifier.padding(start = 50.dp), color = colors.outlineVariant)
}
