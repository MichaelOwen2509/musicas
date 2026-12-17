package app.musicas.dados

import android.net.Uri

/**
 * Uma música da pasta sincronizada pelo Syncthing.
 *
 * Identidade ([id]): o ID do YouTube (11 caracteres entre colchetes no nome do arquivo) ou,
 * para arquivos comuns, "f:" + resumo de nome+tamanho. Nunca o caminho: o arquivo pode mudar
 * de pasta sem perder tags e estatísticas.
 */
data class Musica(
    val id: String,
    val uri: Uri,            // content://media/... (MediaStore)
    val tituloArquivo: String, // título como veio do YouTube
    val titulo: String,      // "limpo" para exibir
    val artista: String,     // da parte "Artista - Título", ou o canal
    val canal: String,       // nome da pasta do servidor
    val duracaoMs: Long,
    val adicionadaEm: Long,  // segundos (data em que o arquivo chegou no celular)
    val pasta: Pasta,        // qual das pastas escolhidas contém o arquivo
    val video: Boolean = false, // .mp4/.mkv…: toca só o som
)

/** 3725 ms → "0:03"; 125000 → "2:05"; 3 725 000 → "1:02:05". */
fun tempo(ms: Long): String {
    val s = (ms.coerceAtLeast(0) / 1000)
    val h = s / 3600
    val m = (s % 3600) / 60
    val ss = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
}

/** Soma das durações: "1 h 12 min" ou "35 min". */
fun duracaoTotal(ms: List<Musica>): String {
    val min = ms.sumOf { it.duracaoMs } / 60000
    return if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
}
