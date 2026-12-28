package app.zaptranscritor

import android.Manifest
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.os.PowerManager
import android.provider.Settings
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.InputType
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private lateinit var store: Store
    private lateinit var etKey: EditText
    private lateinit var tvFolder: TextView
    private lateinit var tvStatus: TextView
    private lateinit var historyBox: LinearLayout
    private lateinit var tvBattery: TextView
    private lateinit var tvDiag: TextView
    private var pad = 0
    private var pending: (() -> Unit)? = null

    /** Pasta padrão: o seletor abre direto nela; basta tocar em "Usar esta pasta". */
    private val defaultFolder: Uri = DocumentsContract.buildDocumentUri(
        "com.android.externalstorage.documents",
        "primary:Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes"
    )

    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) {
            pending = null
        } else {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            store.treeUri = uri.toString()
            store.refKey = 0L
            showFolder()
            pending?.let { pending = null; withSetup(it) }
        }
    }

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast("Sem permissão de notificações o pop-up não aparece.")
        val a = pending
        pending = null
        a?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        History.load(this)

        pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }

        etKey = EditText(this).apply {
            hint = "API Key da Groq (gsk_...)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(store.apiKey)
        }
        tvFolder = TextView(this)
        showFolder()

        val btnFolder = Button(this).apply {
            text = "Escolher outra pasta"
            setOnClickListener { pickFolder.launch(defaultFolder) }
        }
        val btnTest = Button(this).apply { text = "Testar transcrição"; setOnClickListener { withSetup { runTest() } } }
        val btnStart = Button(this).apply { text = "Iniciar"; setOnClickListener { withSetup { startMonitoring() } } }
        val btnStop = Button(this).apply {
            text = "Parar"
            setOnClickListener {
                store.enabled = false
                startService(Intent(this@MainActivity, WatcherService::class.java).setAction(WatcherService.ACTION_STOP))
            }
        }
        tvStatus = TextView(this).apply { text = "Status: ${WatcherService.status.value}"; setPadding(0, pad, 0, 0) }
        historyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tvBattery = TextView(this).apply { setPadding(0, pad, 0, 0) }
        tvDiag = TextView(this)
        val btnBattery = Button(this).apply {
            text = "Remover otimização de bateria"
            setOnClickListener {
                val pm = getSystemService(PowerManager::class.java)
                if (pm.isIgnoringBatteryOptimizations(packageName)) {
                    toast("Já está sem otimização de bateria")
                } else {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                    )
                }
            }
        }

        fun label(t: String) = TextView(this).apply { text = t; setPadding(0, pad, 0, 0) }
        col.addView(label("API Key Groq")); col.addView(etKey)
        col.addView(label("Pasta de áudios")); col.addView(tvFolder); col.addView(btnFolder)
        col.addView(tvBattery); col.addView(btnBattery)
        col.addView(btnTest); col.addView(btnStart); col.addView(btnStop)
        col.addView(tvStatus)
        col.addView(TextView(this).apply {
            text = "Últimas 10 transcrições"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, pad * 2, 0, 0)
        })
        col.addView(historyBox)
        col.addView(TextView(this).apply {
            text = "Últimos encerramentos do app (diagnóstico)"
            setTypeface(null, Typeface.BOLD)
            setPadding(0, pad * 2, 0, 0)
        })
        col.addView(tvDiag)
        setContentView(ScrollView(this).apply { addView(col) })

        lifecycleScope.launch { WatcherService.status.collect { tvStatus.text = "Status: $it" } }
        lifecycleScope.launch { History.entries.collect { renderHistory(it) } }
    }

    private fun showFolder() {
        tvFolder.text = if (store.treeUri.isBlank()) {
            "Padrão: /storage/emulated/0/Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes\n" +
                "(no primeiro uso o Android pede a autorização: toque em \"Usar esta pasta\")"
        } else {
            "Pasta: ${Uri.decode(Uri.parse(store.treeUri).lastPathSegment ?: "")}"
        }
    }

    /** Garante API Key, pasta e permissão de notificações antes de executar a ação. */
    private fun withSetup(action: () -> Unit) {
        val key = etKey.text.toString().trim()
        if (key.isEmpty()) { toast("Informe a API Key"); return }
        store.apiKey = key
        if (store.treeUri.isBlank()) {
            pending = action
            toast("Toque em \"Usar esta pasta\"")
            pickFolder.launch(defaultFolder)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pending = action
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        action()
    }

    private fun startMonitoring() {
        store.enabled = true
        ContextCompat.startForegroundService(this, Intent(this, WatcherService::class.java))
    }

    /** Transcreve o áudio mais recente da pasta, mostra o pop-up e salva no histórico. */
    private fun runTest() {
        val status = WatcherService.status
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val tree = Uri.parse(store.treeUri)
                status.value = "Teste: procurando o áudio mais recente…"
                val f = Engine.newest(this@MainActivity, tree) ?: Engine.newest(this@MainActivity, tree, full = true)
                if (f == null) { status.value = "Teste: nenhum áudio encontrado na pasta"; return@launch }
                status.value = "Teste: transcrevendo ${f.name}…"
                val text = Engine.transcribe(this@MainActivity, f.uri, store.apiKey)
                Engine.deliver(this@MainActivity, f.name, f.modified, text)
                store.refKey = maxOf(store.refKey, f.key)
                status.value = "Teste OK: ${f.name}"
            } catch (e: Exception) {
                status.value = "Falha no teste: ${e.message}"
            }
        }
    }

    private fun renderHistory(list: List<HistoryEntry>) {
        historyBox.removeAllViews()
        if (list.isEmpty()) {
            historyBox.addView(TextView(this).apply { text = "Nenhuma transcrição ainda."; setPadding(0, pad, 0, 0) })
            return
        }
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))
        for (e in list) {
            historyBox.addView(TextView(this).apply {
                text = "${e.file}  (${fmt.format(Date(e.time))})"
                setTypeface(null, Typeface.BOLD)
                setPadding(0, pad, 0, 0)
            })
            historyBox.addView(TextView(this).apply { text = e.text; setTextIsSelectable(true) })
        }
    }

    override fun onResume() {
        super.onResume()
        refreshBattery()
        refreshDiag()
    }

    private fun refreshBattery() {
        val ok = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        tvBattery.text = if (ok) "Bateria: sem otimização ✓"
        else "Bateria: otimizada — o Android pode encerrar o app. Toque no botão abaixo e permita."
    }

    /** Mostra por que o Android encerrou o processo do app nas últimas vezes. */
    private fun refreshDiag() {
        if (Build.VERSION.SDK_INT < 30) { tvDiag.text = ""; return }
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR"))
        val list = try {
            getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(packageName, 0, 5)
        } catch (e: Exception) {
            emptyList()
        }
        tvDiag.text = if (list.isEmpty()) "Nenhum encerramento registrado."
        else list.joinToString("\n") { "${fmt.format(Date(it.timestamp))} — ${reasonName(it.reason)}" }
    }

    private fun reasonName(r: Int): String = when (r) {
        ApplicationExitInfo.REASON_USER_REQUESTED -> "fechado pelo usuário (deslizou o app ou forçou a parada)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "app parado pelo usuário"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "pouca memória"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "uso excessivo de recursos"
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "falha do app (crash)"
        ApplicationExitInfo.REASON_ANR -> "app não respondeu (ANR)"
        ApplicationExitInfo.REASON_FREEZER -> "congelado pelo sistema"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "mudança de permissão"
        ApplicationExitInfo.REASON_EXIT_SELF -> "encerrado pelo próprio app"
        ApplicationExitInfo.REASON_SIGNALED -> "encerrado por sinal do sistema"
        ApplicationExitInfo.REASON_OTHER -> "outro motivo do sistema"
        16 -> "app atualizado"
        else -> "código $r"
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
