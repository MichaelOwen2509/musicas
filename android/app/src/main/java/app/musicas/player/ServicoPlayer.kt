package app.musicas.player

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.musicas.MainActivity

/**
 * O "coração" que toca a música. É um Service: vive separado da tela, por isso a música
 * continua com o app fechado. A MediaSession é o que a notificação, a tela de bloqueio,
 * o fone Bluetooth e o Android Auto enxergam e controlam. A notificação o Media3 cria sozinho.
 */
class ServicoPlayer : MediaSessionService() {
    private var sessao: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            // "true" = pede o foco de áudio: pausa numa ligação, abaixa o volume para o GPS falar
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true) // tirou o fone → pausa
            .setWakeMode(C.WAKE_MODE_LOCAL)    // a CPU não dorme no meio da música com a tela apagada
            .build()
        // Vídeos (.mp4…): desliga a trilha de imagem; decodifica só o som (economiza bateria)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true).build()
        val abrirApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        sessao = MediaSession.Builder(this, player).setSessionActivity(abrirApp).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = sessao

    /** Arrastou o app para fora da lista de recentes: se não está tocando, encerra. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = sessao?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        sessao?.run { player.release(); release() }
        sessao = null
        super.onDestroy()
    }
}
