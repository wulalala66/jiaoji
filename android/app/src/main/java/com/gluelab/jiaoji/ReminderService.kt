package com.gluelab.jiaoji

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 氧化钙温度提醒的常驻前台服务。
 *
 * 为什么要有它：光靠 AlarmManager 在国产系统上很容易被冻结/杀掉；前台服务带一条常驻通知，
 * 进程一直活着，1 秒一跳自己数到点，到点直接发通知 + 振动。
 * AlarmManager 仍然保留做双保险（服务被杀时还能被叫醒一次）。
 */
class ReminderService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var ticker: Job? = null
    private var lastText = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureOngoingChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TempReminder.init(this)
        val s = TempReminder.state.value
        if (!s.running) {
            stopSelf()
            return START_NOT_STICKY
        }
        val n = buildOngoing(s, System.currentTimeMillis())
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ONGOING_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ONGOING_ID, n)
        }
        if (ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    TempReminder.tick(this@ReminderService, now)
                    val cur = TempReminder.state.value
                    if (!cur.running) break
                    val left = ((cur.nextAt ?: now) - now).coerceAtLeast(0L) / 1000L
                    val key = "${cur.index}:$left"
                    if (key != lastText) {
                        lastText = key
                        runCatching {
                            (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                                ?.notify(ONGOING_ID, buildOngoing(cur, now))
                        }
                    }
                    delay(250)
                }
                stopForegroundCompat()
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ticker?.cancel()
        ticker = null
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        }
    }

    private fun buildOngoing(s: ReminderState, now: Long): android.app.Notification {
        val idx = s.index.coerceIn(0, TempReminder.TOTAL - 1)
        val left = ((s.nextAt ?: now) - now).coerceAtLeast(0L)
        val mmss = String.format(Locale.US, "%02d:%02d", left / 60_000L, (left / 1000L) % 60L)
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val pi = open?.let {
            PendingIntent.getActivity(
                this, 0, it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        // 倒计时由 SystemUI 自己走（Chronometer 用 when 作目标时刻），
        // 进程被冻结/杀掉时系统照样一秒一跳，不会停。
        val target = s.nextAt ?: (now + 60_000L)
        return NotificationCompat.Builder(this, CHANNEL_ONGOING)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("氧化钙温度提醒进行中  ${s.index}/${TempReminder.TOTAL}")
            .setContentText("下一次 第 ${s.index + 1} 次 · 第 ${TempReminder.OFFSETS[idx]} 分钟 · 还有 $mmss")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setWhen(target)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .apply { pi?.let { setContentIntent(it) } }
            .build()
    }

    companion object {
        const val ONGOING_ID = 7303
        const val CHANNEL_ONGOING = "jiaoji.ongoing"

        fun ensureOngoingChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ONGOING) != null) return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ONGOING, "温度提醒进行中", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "提醒进行时显示在状态栏，别划掉"
                    setShowBadge(false)
                }
            )
        }
    }
}
