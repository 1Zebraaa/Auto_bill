package com.autobill.app.ui.components

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autobill.app.data.parseYuanToCents
import com.autobill.app.ui.localTime
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun PageTitle(title: String, action: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 31.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.weight(1f))
        action()
    }
}

@Composable
fun PaperCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(22.dp))
            .padding(17.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content
    )
}

@Composable
fun <T> Choices(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { item ->
            val active = item == selected
            Text(
                label(item),
                Modifier.clip(CircleShape).background(if (active) colors.primaryContainer else colors.surface)
                    .clickable { onSelect(item) }.padding(horizontal = 13.dp, vertical = 10.dp),
                color = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, fontSize = 13.sp
            )
        }
    }
}

@Composable
fun <T> ChoiceMenu(
    title: String, options: List<T>, label: (T) -> String, modifier: Modifier = Modifier,
    onSelect: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surface)
                .clickable { open = true }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, Modifier.weight(1f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach {
                DropdownMenuItem(text = { Text(label(it)) }, onClick = {
                    open = false
                    onSelect(it)
                })
            }
        }
    }
}

fun String.amountCents() = parseYuanToCents(this)?.takeIf { it > 0 }

@Composable
fun BillField(
    title: String, value: String, money: Boolean = false, readOnly: Boolean = false,
    onValue: (String) -> Unit
) {
    val invalid = money && value.isNotEmpty() && value.amountCents() == null
    OutlinedTextField(
        value, onValue, Modifier.fillMaxWidth(), label = { Text(title) }, singleLine = true,
        readOnly = readOnly, shape = RoundedCornerShape(15.dp), isError = invalid,
        supportingText = if (invalid) ({ Text("请输入大于 0 的金额，最多两位小数") }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = if (money) KeyboardType.Decimal else KeyboardType.Text)
    )
}

@Composable
fun TransactionTime(millis: Long?, onChange: (Long) -> Unit) {
    val context = LocalContext.current
    val time = (millis ?: System.currentTimeMillis()).localTime()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Hint("交易时间")
        Spacer(Modifier.weight(1f))
        TextButton(onClick = {
            DatePickerDialog(context, { _, y, m, d ->
                onChange(time.with(LocalDate.of(y, m + 1, d)).toInstant().toEpochMilli())
            }, time.year, time.monthValue - 1, time.dayOfMonth).show()
        }) { Text(if (millis == null) "选择日期" else time.toLocalDate().toString()) }
        TextButton(onClick = {
            TimePickerDialog(context, { _, h, m ->
                onChange(time.withHour(h).withMinute(m).withSecond(0).withNano(0).toInstant().toEpochMilli())
            }, time.hour, time.minute, true).show()
        }) { Text(if (millis == null) "选择时间" else time.format(DateTimeFormatter.ofPattern("HH:mm"))) }
    }
}
