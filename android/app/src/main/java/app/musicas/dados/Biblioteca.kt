package app.musicas.dados

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.security.MessageDigest

/**
 * Lê as músicas pelo MediaStore: o "índice de mídia" que o próprio Android mantém
 * de todos os arquivos de áudio e vídeo do aparelho. É bem mais rápido do que abrir pasta por pasta.
 *
 * Entra todo arquivo de um formato aceito ([AUDIO] ou [VIDEO]) que esteja DENTRO de uma das
 * [pastas] escolhidas pelo usuário (subpastas incluídas). De vídeos só se toca o som.
 */
object Biblioteca {
    /** Formatos de áudio (MediaStore.Audio). */
    val AUDIO = setOf("opus", "mp3", "m4a", "aac", "ogg", "oga", "flac", "wav", "mka", "weba", "webm")
    /** Formatos de vídeo (MediaStore.Video): o app toca só a trilha de áudio. */
    val VIDEO = setOf("mp4", "m4v", "mkv", "webm", "mov", "3gp")

    // "Título qualquer [dQw4w9WgXcQ]" (nome sem extensão) → grupo 1 = título, grupo 2 = ID do YouTube
    private val comId = Regex("""^(.*?)\s*\[([A-Za-z0-9_-]{11})]$""")

    private class Linha(
        val uri: Uri, val nomeArquivo: String, val rel: String, val vol: String,
        val duracao: Long, val data: Long, val tamanho: Long, val titulo: String?, val artista: String?,
        val video: Boolean,
    )

    fun ler(ctx: Context, pastas: List<Pasta>): List<Musica> {
        if (pastas.isEmpty()) return emptyList()
        val linhas = consulta(ctx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, AUDIO, false, pastas) +
            // Sem a permissão de vídeos, simplesmente não entram vídeos
            runCatching { consulta(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, VIDEO, true, pastas) }.getOrDefault(emptyList())

        val achadas = LinkedHashMap<String, Musica>()
        for (l in linhas.sortedByDescending { it.data }) {
            val pasta = pastas.first { it.contem(l.vol, l.rel) }
            val semExt = l.nomeArquivo.substringBeforeLast('.')
            // O yt-dlp troca "/" por "⧸" nos nomes; para exibir, volta a ser "/"
            val canal = l.rel.trimEnd('/').substringAfterLast('/').replace('⧸', '/').ifBlank { "Sem canal" }
            val yt = comId.matchEntire(semExt)
            val id: String
            val artista: String
            val titulo: String
            if (yt != null) {
                // Veio do servidor: identidade = ID do YouTube; título vem do nome do arquivo
                id = yt.groupValues[2]
                val (a, t) = Titulos.separa(yt.groupValues[1].replace('⧸', '/'), canal)
                artista = a; titulo = t
            } else {
                // Arquivo comum: identidade = nome + tamanho (continua igual se mudar de pasta);
                // título/artista das tags do arquivo (ID3 etc.), se existirem
                id = "f:" + resumo("${l.nomeArquivo.lowercase()}|${l.tamanho}")
                val tagArtista = l.artista?.takeIf { it.isNotBlank() && it != MediaStore.UNKNOWN_STRING }
                val tagTitulo = l.titulo?.takeIf { it.isNotBlank() && it != semExt }
                if (tagTitulo != null) {
                    titulo = Titulos.limpa(tagTitulo).ifBlank { tagTitulo }
                    artista = tagArtista ?: canal
                } else {
                    val (a, t) = Titulos.separa(semExt, tagArtista ?: canal)
                    artista = a; titulo = t
                }
            }
            if (id in achadas) continue // o mesmo arquivo duas vezes: fica o mais novo
            achadas[id] = Musica(
                id = id, uri = l.uri, tituloArquivo = semExt, titulo = titulo, artista = artista, canal = canal,
                duracaoMs = l.duracao, adicionadaEm = l.data, pasta = pasta, video = l.video,
            )
        }
        return achadas.values.toList()
    }

    private fun consulta(ctx: Context, colecao: Uri, extensoes: Set<String>, video: Boolean, pastas: List<Pasta>): List<Linha> {
        val col = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.VOLUME_NAME,
            MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.TITLE, "artist",
        )
        val saida = ArrayList<Linha>()
        ctx.contentResolver.query(colecao, col, null, null, null)?.use { c ->
            val i = col.map { c.getColumnIndexOrThrow(it) }
            while (c.moveToNext()) {
                val nome = c.getString(i[1]) ?: continue
                if (nome.substringAfterLast('.', "").lowercase() !in extensoes) continue
                val rel = c.getString(i[2]) ?: ""
                val vol = c.getString(i[5]) ?: ""
                if (pastas.none { it.contem(vol, rel) }) continue // fora das pastas escolhidas
                saida += Linha(
                    uri = ContentUris.withAppendedId(colecao, c.getLong(i[0])),
                    nomeArquivo = nome, rel = rel, vol = vol,
                    duracao = c.getLong(i[3]), data = c.getLong(i[4]), tamanho = c.getLong(i[6]),
                    titulo = c.getString(i[7]), artista = c.getString(i[8]), video = video,
                )
            }
        }
        return saida
    }

    /** 12 caracteres de um SHA-1: curto, mas praticamente sem chance de dois arquivos colidirem. */
    private fun resumo(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(6).joinToString("") { "%02x".format(it) }
}

/** Um canal = uma pasta do servidor. */
data class Canal(val nome: String, val musicas: List<Musica>)

fun List<Musica>.canais(): List<Canal> =
    groupBy { it.canal }.map { (n, ms) -> Canal(n, ms) }
        .sortedWith(compareByDescending<Canal> { it.musicas.size }.thenBy { it.nome.lowercase() })

/** Para buscar sem se importar com acento ou maiúscula: "Canção" → "cancao". */
fun String.normaliza(): String =
    java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").lowercase()
