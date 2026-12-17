package app.musicas.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.musicas.dados.Musica
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * O "controle remoto" da tela para o [ServicoPlayer].
 * A tela nunca mexe no ExoPlayer direto: manda comandos por um MediaController
 * e recebe de volta o [Estado] (fila, música atual, tocando ou não…).
 */
class Toca(private val ctx: Context, private val porId: () -> Map<String, Musica>) {

    data class Estado(
        val fila: List<String> = emptyList(), // IDs, na ordem em que vão tocar
        val indice: Int = -1,
        val tocando: Boolean = false,
        val aleatorio: Boolean = false,
        val repetir: Int = Player.REPEAT_MODE_OFF,
        val duracaoMs: Long = 0,
    ) {
        val atualId: String? get() = fila.getOrNull(indice)
    }

    private val _estado = MutableStateFlow(Estado())
    val estado: StateFlow<Estado> = _estado

    private var controle: MediaController? = null
    /** Ordem da lista antes de ligar o aleatório (para voltar a ela ao desligar). */
    private var original: List<String> = emptyList()

    private val ouvinte = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = atualiza()
    }

    fun conectar() {
        if (controle != null) return
        val token = SessionToken(ctx, ComponentName(ctx, ServicoPlayer::class.java))
        val futuro = MediaController.Builder(ctx, token).buildAsync()
        futuro.addListener({
            controle = futuro.get().also { it.addListener(ouvinte) }
            atualiza()
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun desconectar() {
        controle?.release()
        controle = null
    }

    private fun atualiza() {
        val c = controle ?: return
        val ids = (0 until c.mediaItemCount).map { c.getMediaItemAt(it).mediaId }
        _estado.value = _estado.value.copy(
            fila = ids,
            indice = if (ids.isEmpty()) -1 else c.currentMediaItemIndex,
            tocando = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
            repetir = c.repeatMode,
            duracaoMs = c.duration.coerceAtLeast(0),
        )
    }

    fun posicao(): Long = controle?.currentPosition ?: 0

    private fun item(m: Musica) = MediaItem.Builder()
        .setMediaId(m.id)
        .setUri(m.uri)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(m.titulo).setArtist(m.artista).setAlbumTitle(m.canal).build(),
        )
        .build()

    private fun itens(ids: List<String>): List<MediaItem> {
        val mapa = porId()
        return ids.mapNotNull { mapa[it] }.map(::item)
    }

    /** Toca [lista] a partir de [inicio]. Com [aleatorio], a música escolhida vem primeiro e o resto embaralhado. */
    fun tocar(lista: List<Musica>, inicio: Int, aleatorio: Boolean = false) {
        val c = controle ?: return
        if (lista.isEmpty()) return
        original = lista.map { it.id }
        val ordem = if (aleatorio) {
            val primeira = lista.getOrNull(inicio) ?: lista.random()
            listOf(primeira) + lista.filter { it.id != primeira.id }.shuffled()
        } else lista
        c.setMediaItems(ordem.map(::item), if (aleatorio) 0 else inicio.coerceIn(lista.indices), 0)
        c.prepare()
        c.play()
        _estado.value = _estado.value.copy(aleatorio = aleatorio)
    }

    /**
     * Liga/desliga o aleatório SEM interromper a música atual:
     * remove tudo ao redor dela e coloca a nova ordem antes/depois.
     */
    fun alternaAleatorio() {
        val c = controle ?: return
        val e = _estado.value
        val atual = e.atualId ?: return
        val (antes, depois) = if (!e.aleatorio) {
            original = e.fila
            emptyList<String>() to e.fila.filter { it != atual }.shuffled()
        } else {
            val k = original.indexOf(atual)
            if (k < 0) e.fila.take(e.indice) to e.fila.drop(e.indice + 1)
            else original.take(k) to original.drop(k + 1)
        }
        val i = c.currentMediaItemIndex
        if (i + 1 < c.mediaItemCount) c.removeMediaItems(i + 1, c.mediaItemCount)
        if (i > 0) c.removeMediaItems(0, i)
        c.addMediaItems(0, itens(antes))
        c.addMediaItems(itens(depois))
        _estado.value = _estado.value.copy(aleatorio = !e.aleatorio)
    }

    /** Desligado → repetir a fila → repetir a música → desligado. */
    fun alternaRepetir() {
        val c = controle ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun playPause() {
        val c = controle ?: return
        if (c.playWhenReady && c.playbackState != Player.STATE_ENDED) c.pause()
        else {
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0, 0)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun proxima() { controle?.seekToNext() }
    /** Passou de 3 s: volta ao começo da música; senão, vai para a anterior. */
    fun anterior() { controle?.seekToPrevious() }
    fun busca(ms: Long) { controle?.seekTo(ms) }
    fun irPara(indice: Int) { controle?.run { seekTo(indice, 0); play() } }
    fun remove(indice: Int) { controle?.removeMediaItem(indice) }

    fun tocarASeguir(m: Musica) {
        val c = controle ?: return
        if (c.mediaItemCount == 0) { tocar(listOf(m), 0); return }
        c.addMediaItem(c.currentMediaItemIndex + 1, item(m))
    }
}
