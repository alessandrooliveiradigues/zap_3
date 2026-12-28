package app.zaptranscritor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/** Reinicia o monitoramento após reiniciar o telefone ou atualizar o app (se estava ligado). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        try {
            val s = Store(ctx)
            if (!s.enabled || s.apiKey.isBlank() || s.treeUri.isBlank()) return
            ContextCompat.startForegroundService(ctx, Intent(ctx, WatcherService::class.java))
        } catch (_: Exception) {
        }
    }
}
