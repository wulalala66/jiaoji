package com.gluelab.jiaoji

import android.app.AlarmManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import java.util.concurrent.TimeUnit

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
            TensileCard(vals = tensile, focus = focus, base = 0)
            ElongationCard(vals = elong, focus = focus, base = 3)
            OutlinedButton(
                onClick = {
                    tensile.indices.forEach { tensile[it] = "" }
                    elong.indices.forEach { elong[it] = "" }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("清空", color = Ink, fontSize = 15.sp) }

            ReminderCard()
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun TensileCard(vals: MutableList<String>, focus: List<FocusRequester>, base: Int) {
    val nums = vals.map { it.toDoubleOrNull() }
    val avg = if (nums.all { it != null }) nums.sumOf { it!! } / 3.0 else null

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
    val nums = vals.map { it.toDoubleOrNull() }
    val avg = if (nums.all { it != null }) nums.sumOf { it!! } / 3.0 else null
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

/**
 * 氧化钙水中温度提醒：一小时内 20 次（1~10 分钟每分钟，15~60 分钟每 5 分钟）。
 * 走 TempReminder：单闹钟循环重设 + 通知振动。
 */
@Composable
private fun ReminderCard() {
    val ctx = LocalContext.current
    val rs by TempReminder.state.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) {
            Toast.makeText(ctx, "没给通知权限，到点提醒弹不出来；请到系统设置里给「胶记」开通知", Toast.LENGTH_LONG).show()
        }
    }
    val notifOff = remember { mutableStateOf(false) }
    val battOk = remember { mutableStateOf(true) }
    val promoOk = remember { mutableStateOf<Boolean?>(null) }
    fun refreshEnv() {
        notifOff.value = !NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        battOk.value = runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isIgnoringBatteryOptimizations(ctx.packageName) ?: true
        }.getOrDefault(true)
        promoOk.value = TempReminder.promotionAllowed(ctx)
    }
    LaunchedEffect(Unit) { refreshEnv() }

    LaunchedEffect(rs.running) {
        while (rs.running) {
            now = System.currentTimeMillis()
            refreshEnv()
            TempReminder.tick(ctx, now)
            delay(250)
        }
    }

    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("氧化钙温度提醒", style = MaterialTheme.typography.labelMedium, color = Ink3)
            Spacer(Modifier.weight(1f))
            when {
                rs.running -> Text("${rs.index} / ${TempReminder.TOTAL}", style = MaterialTheme.typography.labelMedium, color = Brand)
                rs.finished -> Text("已完成", style = MaterialTheme.typography.labelMedium, color = Brand)
            }
        }
        Spacer(Modifier.height(8.dp))
        TempReminder.OFFSETS.chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { m ->
                    val idx = TempReminder.OFFSETS.indexOf(m)
                    val fired = rs.finished || rs.index > idx
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(26.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(if (fired) BrandSoft else SoftBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$m",
                            fontSize = 11.sp,
                            color = if (fired) Brand else Ink3,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        if (rs.running) {
            val next = rs.nextAt ?: 0L
            val left = (next - now).coerceAtLeast(0L)
            val txt = String.format(
                Locale.US, "%02d:%02d",
                TimeUnit.MILLISECONDS.toMinutes(left),
                TimeUnit.MILLISECONDS.toSeconds(left) % 60,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "下一次 第 ${rs.index + 1} 次 · 第 ${rs.offsetOf(rs.index)} 分钟 · 还有 $txt",
                style = MaterialTheme.typography.bodySmall,
                color = Ink2,
            )
            Spacer(Modifier.height(10.dp))
            if (!battOk.value) {
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("后台被系统冻结会不响铃，点这里把电池优化设为「不限制」", color = Danger, fontSize = 13.sp) }
            }
            OutlinedButton(
                onClick = { TempReminder.stop(ctx) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("停止", color = Ink, fontSize = 15.sp) }
        } else {
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val askFirst = Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    if (askFirst) {
                        askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) {
                        Toast.makeText(ctx, "通知权限被关了，到点提醒弹不出来", Toast.LENGTH_LONG).show()
                    }
                    val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && am != null && !am.canScheduleExactAlarms()) {
                        Toast.makeText(ctx, "请允许「闹钟和提醒」，不然提醒会晚", Toast.LENGTH_LONG).show()
                        runCatching {
                            ctx.startActivity(
                                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + ctx.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    if (!battOk.value) runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    TempReminder.start(ctx)
                    if (promoOk.value == false) TempReminder.openPromotionSettings(ctx)
                },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(containerColor = Brand),
            ) { Text(if (rs.finished) "再来一轮" else "开始（1 小时 · 20 次）", fontSize = 15.sp) }
            if (promoOk.value == false) {
                TextButton(onClick = { TempReminder.openPromotionSettings(ctx) }) {
                    Text("「实时活动」权限没开，流体云不会显示——点这里去打开", color = Danger, fontSize = 13.sp)
                }
            }
            if (notifOff.value) {
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text("通知被关了，点这里去开启", color = Danger, fontSize = 13.sp) }
            }
        }
    }
}
