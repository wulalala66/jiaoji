package com.gluelab.jiaoji

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * 工具：实验室里常做的两个小换算。
 *   · 拉伸强度：三次测量的平均值（每次十以内、三位小数）
 *   · 断裂伸长率：三次测量的平均值 ÷ 25（百分数）
 * 这里只算不存，离开页面不保留。
 */
@Composable
fun ToolsScreen() {
    val tensile = remember { mutableStateListOf("", "", "") }
    val elong = remember { mutableStateListOf("", "", "") }
    val focus = remember { List(6) { FocusRequester() } }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
            Text("工具", style = MaterialTheme.typography.titleLarge, color = Ink)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SamplingAlarmCard()
            TensileCard(vals = tensile, focus = focus, base = 0)
            ElongationCard(vals = elong, focus = focus, base = 3)
            OutlinedButton(
                onClick = {
                    tensile.indices.forEach { tensile[it] = "" }
                    elong.indices.forEach { elong[it] = "" }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("清空", color = Ink, fontSize = 15.sp) }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun SamplingAlarmCard() {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("取样") }
    val cal = remember { java.util.Calendar.getInstance() }
    var hour by remember { mutableStateOf(cal.get(java.util.Calendar.HOUR_OF_DAY).toString().padStart(2, '0')) }
    var minute by remember { mutableStateOf(cal.get(java.util.Calendar.MINUTE).toString().padStart(2, '0')) }
    val preview = if (name.trim().isEmpty()) kind else name.trim() + kind

    AppCard {
        Text("取样闹钟", style = MaterialTheme.typography.labelMedium, color = Ink3)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("取样", "留样").forEach { k ->
                ChoiceChip(k, kind == k, Modifier.weight(1f)) { kind = k }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 30) name = it },
            label = { Text("自定义名称", style = MaterialTheme.typography.labelSmall) },
            placeholder = { Text("例如：大缸（后面自动加上${kind}）", style = MaterialTheme.typography.bodyMedium, color = Ink3) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            textStyle = MaterialTheme.typography.bodyLarge,
            colors = fieldColors(),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("几点几分", style = MaterialTheme.typography.bodyMedium, color = Ink2)
            Spacer(Modifier.weight(1f))
            TimeNum(hour, { hour = it }, "时")
            Text(" : ", style = MaterialTheme.typography.titleMedium, color = Ink3)
            TimeNum(minute, { minute = it }, "分")
        }
        Spacer(Modifier.height(10.dp))
        PrimaryButton("设置闹钟（$preview）", Modifier.fillMaxWidth()) {
            val base = name.trim()
            val label = if (base.isEmpty()) kind else base + kind
            val h = hour.toIntOrNull()
            val m = minute.toIntOrNull()
            when {
                h == null || h !in 0..23 || m == null || m !in 0..59 ->
                    Toast.makeText(ctx, "时间不对：时 0~23，分 0~59", Toast.LENGTH_SHORT).show()
                else -> {
                    val via = SystemTimer.alarmAt(ctx, h, m, label)
                    Toast.makeText(
                        ctx,
                        if (via != null) String.format(Locale.US, "已设闹钟：%s %02d:%02d", label, h, m)
                        else "这台手机找不到可以设闹钟的时钟 App",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }
}

/** 时间输入的小格子：只收两位数字 */
@Composable
private fun TimeNum(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(2)) },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        modifier = Modifier.width(74.dp),
        textStyle = MaterialTheme.typography.titleMedium,
        colors = fieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
    )
}

@Composable
private fun TensileCard(vals: MutableList<String>, focus: List<FocusRequester>, base: Int) {
    val nums = vals.map { it.toDoubleOrNull() }.filterNotNull()
    val avg = if (nums.isNotEmpty()) nums.sum() / nums.size else null

    AppCard {
        Text("拉伸强度", style = MaterialTheme.typography.labelMedium, color = Ink3)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0 until 3) {
                DecField(
                    value = vals[i],
                    onChange = { vals[i] = it },
                    label = "第 ${i + 1} 次",
                    modifier = Modifier.weight(1f),
                    requester = focus[base + i],
                    next = i < 2,
                    onDone = { focus[base + (i + 1).coerceAtMost(2)].requestFocus() },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolResultBox(
                "平均值（MPa）",
                if (avg != null) fmt3(avg) else "—",
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ElongationCard(vals: MutableList<String>, focus: List<FocusRequester>, base: Int) {
    val nums = vals.map { it.toDoubleOrNull() }.filterNotNull()
    val avg = if (nums.isNotEmpty()) nums.sum() / nums.size else null
    val ratio = avg?.div(25.0)

    AppCard {
        Text("断裂伸长率", style = MaterialTheme.typography.labelMedium, color = Ink3)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0 until 3) {
                IntField(
                    value = vals[i],
                    onChange = { vals[i] = it },
                    label = "第 ${i + 1} 次",
                    modifier = Modifier.weight(1f),
                    requester = focus[base + i],
                    next = i < 2,
                    onDone = { focus[base + (i + 1).coerceAtMost(2)].requestFocus() },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolResultBox("平均值", if (avg != null) fmt1(avg) else "—", Modifier.weight(1f))
            ToolResultBox(
                "断裂伸长率",
                if (ratio != null) fmt1(ratio * 100.0) + " %" else "—",
                Modifier.weight(1f),
            )
        }
        if (ratio != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                "平均值 ÷ 25 = ${fmt2(ratio)}",
                style = MaterialTheme.typography.bodySmall,
                color = Ink3,
            )
        }
    }
}

@Composable
private fun ToolResultBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(CardBg)
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Ink3, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleLarge,
            color = if (value == "—") Ink3 else Ink,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmt3(v: Double): String = String.format(Locale.US, "%.3f", v)

/** 十以内三位小数：敲 2 3 4 5 → 2.345 */
@Composable
private fun DecField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    requester: FocusRequester,
    next: Boolean,
    onDone: () -> Unit,
) {
    var tv by remember(value) { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    OutlinedTextField(
        value = tv,
        onValueChange = { nv ->
            val d = nv.text.filter { it.isDigit() }.take(4)
            val v = when {
                d.isEmpty() -> ""
                d.length == 1 -> d
                else -> d[0].toString() + "." + d.substring(1)
            }
            tv = TextFieldValue(v, TextRange(v.length))
            onChange(v)
        },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        modifier = modifier.focusRequester(requester),
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = fieldColors(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = if (next) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onNext = { onDone() }, onDone = { onDone() }),
    )
}

/** 整数：只收数字，最多三位 */
@Composable
private fun IntField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    requester: FocusRequester,
    next: Boolean,
    onDone: () -> Unit,
) {
    var tv by remember(value) { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    OutlinedTextField(
        value = tv,
        onValueChange = { nv ->
            val v = nv.text.filter { it.isDigit() }.take(3)
            tv = TextFieldValue(v, TextRange(v.length))
            onChange(v)
        },
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        singleLine = true,
        modifier = modifier.focusRequester(requester),
        textStyle = MaterialTheme.typography.bodyLarge,
        colors = fieldColors(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            imeAction = if (next) ImeAction.Next else ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onNext = { onDone() }, onDone = { onDone() }),
    )
}
