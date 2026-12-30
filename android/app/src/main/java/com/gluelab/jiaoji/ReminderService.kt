package com.gluelab.jiaoji

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    private var wake: PowerManager.WakeLock? = null

    /** 提醒进行期间：CPU 不休眠 + 静音音频循环防系统冻结（跟 dsh-Go 一样的两招） */
    private fun protect() {
        runCatching {
            if (wake?.isHeld != true) {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jiaoji:reminder").apply {
                    setReferenceCounted(false)
                    // 最长 70 分钟（任务本身 60 分钟），忘释放也会自然过期
                    acquire(70 * 60 * 1000L)
                }
            }
        }
        SilentAudio.start()
    }

    private fun unprotect() {
        runCatching { wake?.let { if (it.isHeld) it.release() } }
        wake = null
        SilentAudio.stop()
    }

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
        protect()
        if (ticker?.isActive != true) {
            ticker = scope.launch {
                while (isActive) {
                    val now = System.currentTimeMillis()
                    TempReminder.tick(this@ReminderService, now)
                    val cur = TempReminder.state.value
                    if (!cur.running) break
                    // 倒计时交给系统 Chronometer 自己走；这里只在「第几次」变化时改一次通知
                    // 实时活动权限可能刚在系统设置里被打开：状态翻转时重发一次，让系统立刻提升成流体云
                    val key = "${cur.index}:${cur.startAt}:${TempReminder.promotionAllowed(this@ReminderService)}"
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
        unprotect()
        super.onDestroy()
    }

    private fun stopForegroundCompat() {
        unprotect()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE)
            else @Suppress("DEPRECATION") stopForeground(true)
        }
    }

    private fun buildOngoing(s: ReminderState, now: Long): android.app.Notification {
        val idx = s.index.coerceIn(0, TempReminder.TOTAL - 1)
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
            .setContentText("下一次 第 ${s.index + 1} 次 · 第 ${TempReminder.OFFSETS[idx]} 分钟 · 到点会响铃并振动")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setSubText("第 ${s.index + 1} 次")
            .setStyle(NotificationCompat.BigTextStyle().bigText("下一次 第 ${s.index + 1} 次 · 第 ${TempReminder.OFFSETS[idx]} 分钟 · 到点会响铃并振动"))
            .setWhen(target)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            // 请求系统把这条常驻通知提升为「实时活动」（Android 16 / ColorOS 16 的流体云胶囊）
            .addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            .apply { pi?.let { setContentIntent(it) } }
            .build()
    }

    companion object {
        const val ONGOING_ID = 7303
        const val CHANNEL_ONGOING = "jiaoji.ongoing.v2"

        fun ensureOngoingChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ONGOING) != null) return
            nm.createNotificationChannel(
                // 用 DEFAULT（无声音不振动）：太低的重要性会被系统折叠、无法提升为实时活动/流体云
                NotificationChannel(CHANNEL_ONGOING, "温度提醒进行中", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "提醒进行时显示在状态栏，别划掉"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
            )
        }
    }
}
