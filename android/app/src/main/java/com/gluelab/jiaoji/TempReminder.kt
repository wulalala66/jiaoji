package com.gluelab.jiaoji

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 一次提醒任务的快照。index = 下一个待提醒的序号（0..19）。 */
data class ReminderState(
    val running: Boolean = false,
    val startAt: Long = 0L,
    val index: Int = 0,
    val finished: Boolean = false,
) {
    fun offsetOf(i: Int): Int = TempReminder.OFFSETS.getOrElse(i) { 0 }
    val nextAt: Long?
        get() = if (running && index < TempReminder.OFFSETS.size)
            startAt + TempReminder.OFFSETS[index] * 60_000L else null
}

/**
 * 氧化钙水中温度测量：一小时内提醒 20 次。
 *   第 1~10 分钟：每分钟一次（10 次）
 *   第 15~60 分钟：每 5 分钟一次（10 次）
 *
 * 设计：时间表 + 单闹钟循环重设。
 *   · 只有一张固定的偏移表 OFFSETS；
 *   · 任何时刻系统里只有一个 AlarmManager 闹钟，到点后按 startAt + 下一个偏移重新算绝对时刻再设下一个；
 *   · 绝对时刻算 delay，不累积误差；如果设备睡着了错过几个点，醒来一次补一条通知（注明漏了几个）并跳过；
 *   · 状态写在独立 SharedPreferences，进程被杀/重启也能接着走（Receiver 里重新读盘）。
 * 没有用「系统时钟」（SET_TIMER/SET_ALARM）：那个是一次性的，也不会回调我们，没法循环重设。
 */
object TempReminder {

    val OFFSETS = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 15, 20, 25, 30, 35, 40, 45, 50, 55, 60)
    const val TOTAL = 20
    const val ACTION = "com.gluelab.jiaoji.MEASURE_REMIND"
    private const val PREFS = "jiaoji_reminder"
    private const val K_START = "startAt"
    private const val K_INDEX = "index"
    private const val K_RUN = "running"
    private const val K_FIN = "finished"
    private const val REQ = 7301
    private const val CHANNEL = "jiaoji.measure.v2"
    private const val NOTIFY_ID = 7302

    private val _state = MutableStateFlow(ReminderState())
    val state: StateFlow<ReminderState> = _state

    fun init(ctx: Context) {
        _state.value = load(ctx.applicationContext)
    }

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(ctx: Context): ReminderState {
        val p = prefs(ctx)
        return ReminderState(
            running = p.getBoolean(K_RUN, false),
            startAt = p.getLong(K_START, 0L),
            index = p.getInt(K_INDEX, 0),
            finished = p.getBoolean(K_FIN, false),
        )
    }

    private fun save(ctx: Context, s: ReminderState) {
        prefs(ctx).edit()
            .putBoolean(K_RUN, s.running)
            .putLong(K_START, s.startAt)
            .putInt(K_INDEX, s.index)
            .putBoolean(K_FIN, s.finished)
            .commit()
        _state.value = s
    }

    /** 开始新一轮（从第一分钟算起） */
    @Synchronized
    fun start(ctx: Context, now: Long = System.currentTimeMillis()) {
        val s = ReminderState(running = true, startAt = now, index = 0, finished = false)
        cancelNotification(ctx)
        save(ctx, s)
        arm(ctx, s)
        sync(ctx)
    }

    /** 按当前状态拉起/停掉常驻前台服务（已停止时，前台服务负责在后台到点提醒） */
    fun sync(ctx: Context) {
        val app = ctx.applicationContext
        runCatching {
            if (_state.value.running) {
                ContextCompat.startForegroundService(app, Intent(app, ReminderService::class.java))
            } else {
                app.stopService(Intent(app, ReminderService::class.java))
            }
        }
    }

    /** 停止当前这一轮，保留进度（下次开始会重新计时） */
    @Synchronized
    fun stop(ctx: Context) {
        disarm(ctx)
        stopSound()
        save(ctx, _state.value.copy(running = false))
        sync(ctx)
    }

    /** 回到未开始状态 */
    @Synchronized
    fun reset(ctx: Context) {
        disarm(ctx)
        cancelNotification(ctx)
        save(ctx, ReminderState())
        sync(ctx)
    }

    /**
     * 检查是否到点。可能一次跨过多个点（设备休眠），只出一条通知、把序号推到最后一个已过点之后。
     * 没到点就什么都不做。
     */
    @Synchronized
    fun tick(ctx: Context, now: Long = System.currentTimeMillis()) {
        val app = ctx.applicationContext
        val s = _state.value
        if (!s.running) return
        val elapsed = now - s.startAt
        var last = -1
        for (i in s.index until TOTAL) {
            if (OFFSETS[i] * 60_000L <= elapsed) last = i else break
        }
        if (last < 0) return
        val dueCount = last - s.index + 1
        notifyNow(app, last + 1, OFFSETS[last], dueCount - 1)
        val next = s.copy(index = last + 1)
        if (next.index >= TOTAL) {
            disarm(app)
            save(app, next.copy(running = false, finished = true))
        } else {
            save(app, next)
            arm(app, next)
        }
    }

    /** 开机后把还在跑的任务重新接上 */
    @Synchronized
    fun rearm(ctx: Context, now: Long = System.currentTimeMillis()) {
        val app = ctx.applicationContext
        _state.value = load(app)
        val s = _state.value
        if (!s.running) return
        tick(app, now)
        val cur = _state.value
        if (cur.running) arm(app, cur)
        sync(app)
    }

    // ---------------- 闹钟（任意时刻只有一个）

    private fun pending(ctx: Context, s: ReminderState? = null): PendingIntent {
        val app = ctx.applicationContext
        val i = Intent(app, ReminderReceiver::class.java).setAction(ACTION)
        if (s != null) {
            // 内容随闹钟一起带上：即使进程被回收、状态读取有延迟，Receiver 也知道该提醒哪一次
            i.putExtra("targetAt", s.nextAt ?: 0L)
            i.putExtra("index", s.index)
            i.putExtra("count", s.index + 1)
            i.putExtra("minute", s.offsetOf(s.index))
        }
        return PendingIntent.getBroadcast(
            app, REQ, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun arm(ctx: Context, s: ReminderState) {
        val target = s.nextAt ?: return
        val app = ctx.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = pending(ctx, s)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        runCatching {
            if (exact) {
                // 用「闹钟级」闹钟（AlarmClockInfo）：系统按闹钟对待，Doze / 后台冻结都不推迟，
                // 状态栏还会出现闹钟图标；setExactAndAllowWhileIdle 在国产系统上会被当成普通广播压后
                val show = app.packageManager.getLaunchIntentForPackage(app.packageName)?.let {
                    PendingIntent.getActivity(
                        app, 0, it,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                } ?: pi
                am.setAlarmClock(AlarmManager.AlarmClockInfo(target, show), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pi)
            }
        }
    }

    private fun disarm(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
        if (am != null) runCatching { am.cancel(pending(ctx)) }
    }

    // ---------------- 通知 / 振动

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "氧化钙温度提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "一小时 20 次查看温度（声音由 App 自己播放闹铃，这里设为静音避免重复）"
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    /** 自己合成的「嘀嘀」双响铃（USAGE_ALARM，静音模式也能响，起音没有延迟），响 8 秒自动停 */
    private fun playSound(ctx: Context) {
        AlarmTone.start(8.0)
    }

    private fun stopSound() {
        AlarmTone.stop()
    }

    /**
     * 系统是否允许本 App 发「实时活动」(promoted ongoing notification)：
     * Android 16 的 NotificationManager.canPostPromotedNotifications()（走反射，compileSdk 35 没有该方法）。
     * 返回 null = 这台机器不支持（Android 16 以下）。
     */
    fun promotionAllowed(ctx: Context): Boolean? {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return null
        return runCatching {
            nm.javaClass.getMethod("canPostPromotedNotifications").invoke(nm) as? Boolean
        }.getOrNull()
    }

    /** 打开系统的「实时活动」开关页（Android 16）；打不开就退到应用的通知设置、再退到应用详情。 */
    fun openPromotionSettings(ctx: Context) {
        val list = ArrayList<Intent>()
        // 渠道被调到「最低」时不可能被提升，先去渠道设置
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val ch = nm?.getNotificationChannel(ReminderService.CHANNEL_ONGOING)
            if (ch != null && ch.importance <= NotificationManager.IMPORTANCE_MIN) {
                list.add(
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, ReminderService.CHANNEL_ONGOING)
                )
            }
        }
        list.add(Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        list.add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        list.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        for (i in list) {
            if (runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    fun silence(ctx: Context) {
        stopSound()
    }

    private fun notifyNow(ctx: Context, count: Int, minute: Int, missed: Int) {
        playSound(ctx)
        vibrate(ctx)
        runCatching {
            ensureChannel(ctx)
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return@runCatching
            val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            val pi = open?.let {
                PendingIntent.getActivity(
                    ctx, 0, it,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val body = if (missed > 0) "已到第 $minute 分钟（前面漏了 $missed 个点）" else "已到第 $minute 分钟"
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentTitle("该测温度了  $count/$TOTAL")
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setVibrate(longArrayOf(0, 500, 250, 500))
                .apply { pi?.let { setContentIntent(it) } }
                .build()
            nm.notify(NOTIFY_ID, n)
        }
    }

    private fun cancelNotification(ctx: Context) {
        stopSound()
        runCatching {
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIFY_ID)
        }
    }

    private fun vibrate(ctx: Context) {
        runCatching {
            val pattern = longArrayOf(0, 500, 250, 500, 250, 500)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = ctx.getSystemService(VibratorManager::class.java) ?: return
                vm.defaultVibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
                @Suppress("DEPRECATION")
                v.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        }
    }
}

/** 闹钟到点 / 开机后重新接上。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        TempReminder.init(app)
        when (intent.action) {
            TempReminder.ACTION -> {
                TempReminder.tick(app)
                TempReminder.sync(app)
            }
            Intent.ACTION_BOOT_COMPLETED -> TempReminder.rearm(app)
        }
    }
}
