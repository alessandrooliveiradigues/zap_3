package app.zaptranscritor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A cada 10 s procura na pasta um áudio mais recente que a referência (último tratado).
 * Se houver, transcreve só o mais recente, mostra o pop-up e salva no histórico.
 */
class WatcherService : Service() {

    companion object {
        const val ACTION_STOP = "app.zaptranscritor.STOP"
        private const val CHANNEL = "watcher_min"
        private const val NOTIF_ID = 1
        private const val POLL_MS = 10_000L
        private const val MIN_AGE_MS = 3_000L     // evita pegar arquivo ainda sendo gravado
        private const val MAX_ATTEMPTS = 3

        val status = MutableStateFlow("Parado")
        @Volatile var running = false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val store by lazy { Store(applicationContext) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            try { store.enabled = false } catch (_: Exception) {}
            Watchdog.cancel(this)
            stopSelf()
            return START_NOT_STICKY
        }
        createChannel()
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        running = true
        Watchdog.schedule(this)
        if (job == null) {
            cacheDir.listFiles()?.filter { it.name.startsWith("chunk_") }?.forEach { it.delete() }
            job = scope.launch { loop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        job?.cancel()
        scope.cancel()
        status.value = "Parado"
        super.onDestroy()
    }

    private suspend fun loop() {
        val attempts = HashMap<Long, Int>()
        while (currentCoroutineContext().isActive) {
            try {
                cycle(attempts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                status.value = "Erro: ${e.message}"
            }
            delay(POLL_MS)
        }
    }

    private fun cycle(attempts: MutableMap<Long, Int>) {
        if (store.treeUri.isBlank()) { status.value = "Pasta não configurada"; return }
        val newest = try {
            Engine.newest(this, Uri.parse(store.treeUri))
        } catch (e: SecurityException) {
            status.value = "Sem acesso à pasta — escolha novamente"
            return
        }

        // Primeira vez: define a referência com o áudio mais recente que já existe (não transcreve).
        if (store.refKey == 0L) {
            store.refKey = newest?.key ?: 1L
            status.value = "Monitorando — referência: ${newest?.name ?: "pasta vazia"}"
            return
        }
        if (newest == null || newest.key <= store.refKey) {
            status.value = "Monitorando — aguardando novos áudios"
            return
        }
        if (System.currentTimeMillis() - newest.modified <= MIN_AGE_MS) return
        if (!online()) { status.value = "Sem internet — aguardando conexão"; return }
        process(newest, attempts)
    }

    private fun process(f: Engine.AudioNode, attempts: MutableMap<Long, Int>) {
        try {
            status.value = "Transcrevendo ${f.name}…"
            val text = Engine.transcribe(this, f.uri, store.apiKey)
            Engine.deliver(this, f.name, f.modified, text)
            store.refKey = f.key
            status.value = "OK: ${f.name}"
        } catch (e: Exception) {
            val n = (attempts[f.key] ?: 0) + 1
            attempts[f.key] = n
            if (n >= MAX_ATTEMPTS) {
                History.add(this, HistoryEntry(f.modified, f.name, "Falha na transcrição: ${e.message}"))
                store.refKey = f.key
            }
            status.value = "Falha ($n/$MAX_ATTEMPTS) ${f.name}: ${e.message}"
        }
    }

    private fun online(): Boolean =
        getSystemService(ConnectivityManager::class.java).activeNetwork != null

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("watcher") // canal antigo
        val ch = NotificationChannel(CHANNEL, "Monitoramento (discreto)", NotificationManager.IMPORTANCE_MIN)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    /** Notificação fixa obrigatória do Android, mínima e sem atualizações de texto. */
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Zap Transcritor")
            .setContentText("Ativo")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setShowWhen(false)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
    }
}
