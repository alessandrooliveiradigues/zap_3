package app.zaptranscritor

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Configurações (criptografadas). */
class Store(context: Context) {
    private val p: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "cfg",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var apiKey: String
        get() = p.getString("key", "") ?: ""
        set(v) = p.edit().putString("key", v).apply()

    var treeUri: String
        get() = p.getString("tree", "") ?: ""
        set(v) = p.edit().putString("tree", v).apply()

    /** true enquanto o usuário quer o monitoramento ligado (usado no início automático). */
    var enabled: Boolean
        get() = p.getBoolean("enabled", false)
        set(v) = p.edit().putBoolean("enabled", v).apply()

    /**
     * Referência: chave (data + número sequencial do nome) do último áudio já tratado.
     * 0 = ainda não definida; só áudios com chave maior são transcritos.
     */
    var refKey: Long
        get() = p.getLong("ref", 0L)
        set(v) = p.edit().putLong("ref", v).apply()
}
