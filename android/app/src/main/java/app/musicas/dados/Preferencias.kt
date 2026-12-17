package app.musicas.dados

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Uma pasta onde o app procura músicas (as subpastas entram junto).
 *
 * Guardamos do jeito que o MediaStore entende: o [volume] ("external_primary" = memória interna,
 * ou o código do cartão SD, ex. "1a2b-3c4d") e o [caminho] relativo, ex. "Music/Musicas/".
 */
data class Pasta(val volume: String, val caminho: String) {
    val nome: String get() = caminho.trimEnd('/').substringAfterLast('/').ifBlank { "Raiz" }
    val descricao: String
        get() = (if (volume == MediaStore.VOLUME_EXTERNAL_PRIMARY) "Memória interna" else "Cartão SD") +
            (if (caminho.isEmpty()) "" else "/" + caminho.trimEnd('/'))

    /** O arquivo em [vol]/[rel] está dentro desta pasta? */
    fun contem(vol: String, rel: String) = vol.equals(volume, true) && rel.startsWith(caminho, ignoreCase = true)

    /** Uma pasta oculta (".algo") nunca entra no índice de mídia do Android. */
    val oculta: Boolean get() = caminho.split('/').any { it.startsWith(".") }

    internal val chave get() = "$volume|$caminho"

    companion object {
        internal fun deChave(s: String) = Pasta(s.substringBefore('|'), s.substringAfter('|', ""))

        /**
         * Converte o que o seletor de pastas do Android devolve
         * (content://com.android.externalstorage.documents/tree/primary%3AMusic%2FMusicas)
         * em Pasta("external_primary", "Music/Musicas/"). Null = não é uma pasta do aparelho (ex.: Google Drive).
         */
        fun deUri(uri: Uri): Pasta? {
            if (uri.authority != "com.android.externalstorage.documents") return null
            val id = DocumentsContract.getTreeDocumentId(uri)           // "primary:Music/Musicas"
            val vol = id.substringBefore(':')
            val rel = id.substringAfter(':', "").trim('/')
            return Pasta(
                volume = if (vol == "primary") MediaStore.VOLUME_EXTERNAL_PRIMARY else vol.lowercase(),
                caminho = if (rel.isEmpty()) "" else "$rel/",
            )
        }
    }
}

/** Configurações simples do app (guardadas em SharedPreferences). */
class Preferencias(ctx: Context) {
    private val sp = ctx.getSharedPreferences("config", Context.MODE_PRIVATE)

    private val _amoled = MutableStateFlow(sp.getBoolean("amoled", false))
    /** true = tema preto AMOLED; false = azul-escuro (padrão). */
    val amoled: StateFlow<Boolean> = _amoled

    fun mudaAmoled(v: Boolean) {
        sp.edit().putBoolean("amoled", v).apply()
        _amoled.value = v
    }

    private val _pastas = MutableStateFlow(
        sp.getString("pastas", "")!!.lines().filter { it.isNotBlank() }.map(Pasta::deChave),
    )
    /** Pastas escolhidas pelo usuário, na ordem em que foram adicionadas. */
    val pastas: StateFlow<List<Pasta>> = _pastas

    private fun salvaPastas(l: List<Pasta>) {
        sp.edit().putString("pastas", l.joinToString("\n") { it.chave }).apply()
        _pastas.value = l
    }

    fun adicionaPasta(p: Pasta) { if (p !in _pastas.value) salvaPastas(_pastas.value + p) }
    fun removePasta(p: Pasta) = salvaPastas(_pastas.value - p)
}
