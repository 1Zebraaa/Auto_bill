package com.autobill.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.autobill.app.data.BillRecordEntity
import com.autobill.app.data.BillStatus
import com.autobill.app.data.computeSummary
import com.autobill.app.ui.AutoBillViewModel
import com.autobill.app.ui.PendingFilter
import com.autobill.app.ui.components.Choices
import com.autobill.app.ui.components.Hint
import com.autobill.app.ui.components.StubProgressTicket
import com.autobill.app.ui.components.TicketStubCard
import com.autobill.app.ui.localTime
import com.autobill.app.ui.theme.tone
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun PendingScreen(model: AutoBillViewModel, pick: () -> Unit, openListener: () -> Unit, notify: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val today = model.today
    val stats = remember(model.records, today) {
        computeSummary(model.records.filter { it.txnTimeMillis.localTime().toLocalDate() == today })
    }
    val gradient = Brush.linearGradient(listOf(tone(0xFF6E4B3A, 0xFF3A2820), tone(0xFF9E7660, 0xFF563C2F)))
    Column(Modifier.fillMaxSize().background(gradient).statusBarsPadding()) {
        if (!keyboard) {
            Row(
                Modifier.fillMaxWidth().padding(start = 23.dp, end = 18.dp, top = 18.dp, bottom = 24.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("今天", color = Color.White, fontSize = 35.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        today.format(DateTimeFormatter.ofPattern("EEE · M月d日", Locale.CHINA)),
                        color = Color.White.copy(0.83f), fontSize = 14.sp
                    )
                }
                GlassAction(Icons.Outlined.AddPhotoAlternate, "导入截图", pick)
                GlassAction(Icons.Outlined.Add, "手动记一笔") { model.showEditor() }
            }
        }
        Column(
            Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .background(colors.surfaceVariant).navigationBarsPadding()
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = 11.dp)
                    .size(36.dp, 4.dp).background(colors.outline.copy(0.52f), CircleShape)
            )
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = if (keyboard) 22.dp else 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { ListenerBanner(model, openListener, notify) }
                item { StubProgressTicket(stats) }
                item {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("待办", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Spacer(Modifier.weight(1f))
                        Hint("${model.pendingRows.size} 笔")
                    }
                }
                item {
                    Choices(PendingFilter.entries, model.pendingFilter, {
                        if (it == PendingFilter.REVIEW && model.review.isNotEmpty()) "${it.label} ${model.review.size}"
                        else it.label
                    }) { model.pendingFilter = it }
                }
                items(model.pendingRows, key = { it.id }) { bill ->
                    TicketStubCard(bill, { model.showEditor(bill) }) { PendingActions(model, bill) }
                }
                if (model.pendingRows.isEmpty()) item {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.CheckCircle, null, Modifier.size(36.dp), tint = colors.primary)
                        Text(
                            when (model.pendingFilter) {
                                PendingFilter.ALL -> "没有待补用途的账单"
                                PendingFilter.YESTERDAY -> "昨日没有待补用途的账单"
                                PendingFilter.REVIEW -> "没有需要核对的账单"
                            },
                            fontWeight = FontWeight.Bold
                        )
                        Hint("可以导入支付详情截图，或点 ＋ 记一笔")
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(
        onClick, Modifier.size(46.dp).background(Color.White.copy(0.15f), CircleShape)
            .border(1.dp, Color.White.copy(0.23f), CircleShape)
    ) { Icon(icon, label, tint = Color.White) }
}

@Composable
private fun ListenerBanner(model: AutoBillViewModel, openListener: () -> Unit, notify: () -> Unit) {
    val status by model.listener.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    val linked = model.listenerEnabled && status.connected
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surface)
            .clickable { expanded = !expanded }.padding(horizontal = 13.dp, vertical = 5.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(
                Icons.Outlined.Notifications, null, Modifier.size(20.dp),
                tint = if (linked) tone(0xFF25825D, 0xFF8FD9B2) else tone(0xFFB26B21, 0xFFFFBE70)
            )
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        !model.listenerEnabled -> "开启支付通知监听"
                        !linked -> "已授权，等待监听连接"
                        !model.notificationsEnabled -> "监听已连接 · 提醒未开"
                        else -> "支付通知监听中"
                    },
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
                Hint(if (expanded) "收起说明" else "点此查看 HyperOS 保活提示")
            }
            when {
                !model.listenerEnabled -> TextButton(onClick = openListener) { Text("去授权") }
                !model.notificationsEnabled -> TextButton(onClick = notify) { Text("开提醒") }
                else -> TextButton(onClick = openListener) { Text("管理") }
            }
        }
        if (expanded || !model.listenerEnabled) {
            Hint(
                "支持中/英文微信、支付宝与招行（95555 短信 / 招行 App）的支付通知。" +
                    "全量采集日志会记录本机全部非持续通知，可在设置中随时开关或清空。" +
                    if (expanded) "在 HyperOS 应用管理中允许自启动，将省电策略设为无限制，并保留支付通知内容。" else "",
                Modifier.padding(bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun PendingActions(model: AutoBillViewModel, bill: BillRecordEntity) {
    val focus = LocalFocusManager.current
    Column(Modifier.padding(horizontal = 12.dp)) {
        if (bill.statusEnum == BillStatus.PENDING) {
            val value = model.drafts[bill.id] ?: bill.purpose
            OutlinedTextField(
                value, { model.typePurpose(bill.id, it) }, Modifier.fillMaxWidth().padding(top = 10.dp),
                placeholder = { Text("写下用途，停笔 1 秒自动保存", fontSize = 14.sp) },
                singleLine = true, shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    model.saveQuickPurpose(bill.id, value)
                    focus.clearFocus()
                })
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { model.showEditor(bill, guide = false, autoPickImage = true) }) { Text("识图补全") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { model.markIgnored(bill.id) }) { Text("忽略", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            TextButton(onClick = { model.showEditor(bill) }) { Text(if (bill.hasConflict) "核对金额" else "详情") }
            if (bill.statusEnum == BillStatus.CANDIDATE && !bill.hasConflict) {
                TextButton(onClick = { model.confirmCandidate(bill) }) { Text("确认") }
            }
        }
    }
}
