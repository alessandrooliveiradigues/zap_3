package app.zaptranscritor

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Vigia: a cada ~15 min confere se o serviço está rodando e, se foi encerrado, reinicia. */
object Watchdog {
    private const val INTERVAL_MS = 15 * 60_000L

    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 7, Intent(ctx, WatchdogReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun schedule(ctx: Context) {
        try {
            val am = ctx.getSystemService(AlarmManager::class.java)
            am.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + INTERVAL_MS, pending(ctx)
            )
        } catch (_: Exception) {
        }
    }

    fun cancel(ctx: Context) {
        try { ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx)) } catch (_: Exception) {}
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        try {
            val s = Store(ctx)
            if (!s.enabled || s.apiKey.isBlank() || s.treeUri.isBlank()) return
            Watchdog.schedule(ctx)
            if (!WatcherService.running) {
                ContextCompat.startForegroundService(ctx, Intent(ctx, WatcherService::class.java))
            }
        } catch (_: Exception) {
        }
    }
}
