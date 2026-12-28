package app.zaptranscritor

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File

data class HistoryEntry(val time: Long, val file: String, val text: String)

/** Histórico dos últimos 10 áudios transcritos (os mais antigos são apagados). */
object History {
    private const val FILE = "history.jsonl"
    private const val MAX = 10

    val entries = MutableStateFlow<List<HistoryEntry>>(emptyList()) // mais recente primeiro
    private var loaded = false

    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return
        val list = f.readLines().mapNotNull { line ->
            try {
                val o = JSONObject(line)
                HistoryEntry(o.getLong("t"), o.getString("f"), o.getString("x"))
            } catch (e: Exception) { null }
        }
        entries.value = list.takeLast(MAX).reversed()
    }

    @Synchronized
    fun add(ctx: Context, e: HistoryEntry) {
        load(ctx)
        val list = (listOf(e) + entries.value).take(MAX)
        entries.value = list
        File(ctx.filesDir, FILE).writeText(
            list.reversed().joinToString("\n") {
                JSONObject().put("t", it.time).put("f", it.file).put("x", it.text).toString()
            }
        )
    }
}
