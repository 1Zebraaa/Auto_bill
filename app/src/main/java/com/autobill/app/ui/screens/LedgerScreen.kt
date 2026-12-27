package com.autobill.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autobill.app.data.BillChannel
import com.autobill.app.data.BillSummaryStats
import com.autobill.app.data.computeSummary
import com.autobill.app.data.formatYuan
import com.autobill.app.ui.AutoBillViewModel
import com.autobill.app.ui.Period
import com.autobill.app.ui.StatusGroup
import com.autobill.app.ui.components.ChoiceMenu
import com.autobill.app.ui.components.Choices
import com.autobill.app.ui.components.CungenAmountText
import com.autobill.app.ui.components.Hint
import com.autobill.app.ui.components.PageTitle
import com.autobill.app.ui.components.PaperCard
import com.autobill.app.ui.components.TicketStubCard
import com.autobill.app.ui.localTime

@Composable
fun LedgerScreen(model: AutoBillViewModel, export: () -> Unit) {
    val rows = model.ledger
    val stats = remember(rows) { computeSummary(rows) }
    val dates = remember(rows) { rows.groupBy { it.txnTimeMillis.localTime().toLocalDate() } }
    LazyColumn(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)
            .statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        item { PageTitle("账单") { TextButton(onClick = export) { Text("导出 CSV") } } }
        item {
            OutlinedTextField(
                model.keyword, { model.keyword = it }, Modifier.fillMaxWidth(), singleLine = true,
                shape = RoundedCornerShape(20.dp),
                placeholder = { Text("搜索用途、商户、金额或单号", fontSize = 14.sp) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = {
                    if (model.keyword.isNotEmpty()) IconButton(onClick = { model.keyword = "" }) {
                        Icon(Icons.Outlined.Close, "清空搜索")
                    }
                }
            )
        }
        item { Choices(Period.entries, model.period, { it.label }) { model.period = it } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceMenu(
                    model.channel?.label ?: "全部渠道", listOf(null) + BillChannel.entries,
                    { it?.label ?: "全部渠道" }, Modifier.weight(1f)
                ) { model.channel = it }
                ChoiceMenu(model.group.label, StatusGroup.entries, { it.label }, Modifier.weight(1f)) { model.group = it }
            }
        }
        item { LedgerTotals(stats) }
        if (rows.isEmpty()) item {
            Hint("暂无符合筛选条件的账单", Modifier.padding(vertical = 16.dp))
        }
        dates.forEach { (date, bills) ->
            item(key = date.toString()) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(date.toString(), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Spacer(Modifier.weight(1f))
                    Hint("${bills.size} 笔 · 支出 ¥${formatYuan(computeSummary(bills).expenseCents)}")
                }
            }
            items(bills, key = { it.id }) { bill ->
                TicketStubCard(bill, onClick = { model.showEditor(bill) })
            }
        }
    }
}

@Composable
private fun LedgerTotals(stats: BillSummaryStats) {
    val colors = MaterialTheme.colorScheme
    PaperCard {
        Column {
            Hint("计入支出 · ${stats.expenseCount} 笔")
            CungenAmountText(stats.expenseCents, Modifier.horizontalScroll(rememberScrollState()), size = 34)
        }
        Row {
            Column(Modifier.weight(1f)) {
                Hint("已完成 · ${stats.completedCount} 笔")
                CungenAmountText(stats.completedExpenseCents, Modifier.horizontalScroll(rememberScrollState()), size = 19)
            }
            Column(Modifier.weight(1f)) {
                Hint("待补用途 · ${stats.pendingCount} 笔")
                CungenAmountText(stats.pendingExpenseCents, Modifier.horizontalScroll(rememberScrollState()), size = 19)
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Text(
            "收入 ¥${formatYuan(stats.incomeCents)}    退款 ¥${formatYuan(stats.refundCents)}",
            color = colors.primary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp
        )
        Hint("收入、退款、已忽略 ${stats.ignoredCount} 笔与待确认 ${stats.candidateCount} 笔均不计入支出")
    }
}
