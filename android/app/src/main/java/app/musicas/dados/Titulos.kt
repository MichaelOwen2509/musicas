package app.musicas.dados

/**
 * "Títulos limpos": tira do título o que é coisa do YouTube, só para exibir.
 * O arquivo nunca é renomeado.
 */
object Titulos {
    // Um trecho entre ( ) ou [ ] que contenha uma destas palavras é removido inteiro.
    private val lixo = Regex(
        """\s*[(\[][^)\]]*(official|oficial|lyric|letra|legendad|tradu|visualizer|audio|áudio|clipe|video|vídeo|\bhd\b|4k|amv|\bmv\b)[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val aspas = Regex("[“”\"]")
    private val barraFinal = Regex("""\s+\|.*$""")   // "Música | Canal X" → "Música"
    private val espacos = Regex("""\s{2,}""")

    fun limpa(t: String): String =
        t.replace(lixo, "").replace(aspas, "").replace(barraFinal, "").replace(espacos, " ").trim()

    /**
     * Posição do primeiro " - " que está FORA de parênteses/colchetes,
     * ou -1. Ex.: "Half Alive (From X - The Album)" → -1 (o " - " está dentro).
     */
    fun separador(t: String): Int {
        var nivel = 0
        for (k in t.indices) {
            when (t[k]) {
                '(', '[' -> nivel++
                ')', ']' -> nivel = maxOf(0, nivel - 1)
                else -> if (nivel == 0 && t.startsWith(" - ", k)) return k
            }
        }
        return -1
    }

    /** Devolve (artista, título). Sem " - ", o artista é o canal. */
    fun separa(tituloArquivo: String, canal: String): Pair<String, String> {
        val limpo = limpa(tituloArquivo).ifBlank { tituloArquivo }
        val i = separador(limpo)
        if (i <= 0) return canal to limpo
        val artista = limpo.substring(0, i).trim()
        val titulo = limpo.substring(i + 3).trim()
        return if (titulo.isEmpty()) canal to limpo else artista to titulo
    }
}
