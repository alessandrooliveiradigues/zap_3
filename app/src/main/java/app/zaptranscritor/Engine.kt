package app.zaptranscritor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.app.NotificationCompat
import java.io.File

/** Busca do áudio mais recente, transcrição e entrega (pop-up + histórico). */
object Engine {
    class AudioNode(val uri: Uri, val name: String, val modified: Long, val key: Long)
    private class Node(val docId: String, val uri: Uri, val name: String, val isDir: Boolean, val modified: Long)

    private val EXT = setOf("opus", "ogg", "m4a", "mp3", "aac", "amr")
    private val NAME = Regex("^[A-Za-z]+-(\\d{8})-WA(\\d+)")   // PTT-20261223-WA0019.opus
    private const val RECENT_DIRS = 3
    private const val CHANNEL = "transcricao"

    /** Chave de ordem de chegada: data do nome * 100000 + número sequencial. */
    fun keyOf(name: String): Long? {
        val m = NAME.find(name) ?: return null
        return m.groupValues[1].toLong() * 100_000L + (m.groupValues[2].toLongOrNull() ?: 0L).coerceAtMost(99_999L)
    }

    /** Áudio recebido mais recente. Por padrão olha só as subpastas mais recentes (rápido). */
    fun newest(ctx: Context, tree: Uri, full: Boolean = false): AudioNode? {
        val out = ArrayList<AudioNode>()
        scan(ctx, tree, DocumentsContract.getTreeDocumentId(tree), !full, out)
        return out.maxByOrNull { it.key }
    }

    private fun children(ctx: Context, tree: Uri, parentId: String): List<Node> {
        val out = ArrayList<Node>()
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        ctx.contentResolver.query(uri, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                out.add(
                    Node(
                        id,
                        DocumentsContract.buildDocumentUriUsingTree(tree, id),
                        c.getString(1) ?: "",
                        c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
                        c.getLong(3)
                    )
                )
            }
        }
        return out
    }

    /** Ignora subpastas "Sent" (áudios enviados). */
    private fun scan(ctx: Context, tree: Uri, parentId: String, recentOnly: Boolean, out: MutableList<AudioNode>) {
        val dirs = ArrayList<Node>()
        for (n in children(ctx, tree, parentId)) {
            if (n.isDir) {
                if (!n.name.equals("Sent", ignoreCase = true)) dirs.add(n)
            } else {
                val ext = n.name.substringAfterLast('.', "").lowercase()
                val k = keyOf(n.name)
                if (ext in EXT && k != null) out.add(AudioNode(n.uri, n.name, n.modified, k))
            }
        }
        val chosen = if (recentOnly) dirs.sortedByDescending { it.modified }.take(RECENT_DIRS) else dirs
        for (d in chosen) scan(ctx, tree, d.docId, recentOnly, out)
    }

    /** Converte para WAV 16 kHz mono (em pedaços de 10 min) e transcreve na Groq. */
    fun transcribe(ctx: Context, uri: Uri, apiKey: String): String {
        val chunks = ArrayList<File>()
        try {
            chunks += AudioConverter.toWavChunks(ctx, uri, ctx.cacheDir)
            val sb = StringBuilder()
            for (c in chunks) {
                val t = GroqClient.transcribe(c, apiKey).trim()
                if (t.isNotEmpty()) { if (sb.isNotEmpty()) sb.append(' '); sb.append(t) }
            }
            return sb.toString()
        } finally {
            chunks.forEach { it.delete() }
        }
    }

    /** Salva no histórico e mostra o pop-up. */
    fun deliver(ctx: Context, name: String, time: Long, text: String) {
        val shown = text.ifBlank { "(sem fala reconhecida)" }
        History.add(ctx, HistoryEntry(time, name, shown))
        popup(ctx, "Transcrição — $name", shown)
    }

    private fun popup(ctx: Context, title: String, text: String) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, "Transcrições", NotificationManager.IMPORTANCE_HIGH)
                ch.enableVibration(true)
                nm.createNotificationChannel(ch)
            }
            val open = PendingIntent.getActivity(
                ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            nm.notify((System.currentTimeMillis() and 0x7fffffffL).toInt(), n)
        } catch (_: Exception) {
        }
    }
}
