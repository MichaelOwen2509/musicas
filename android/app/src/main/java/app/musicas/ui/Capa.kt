package app.musicas.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import app.musicas.dados.Musica
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.math.absoluteValue

/**
 * Capas: a imagem que vem DENTRO do arquivo .opus (quando o servidor gravou uma).
 * Sem capa → um quadrado colorido (cor fixa a partir do ID) com uma nota musical.
 * Tudo offline: nada é baixado da internet.
 */
object Capas {
    // Guarda até ~24 MB de capas já decodificadas na memória
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val semCapa = Collections.synchronizedSet(HashSet<String>())
    private val cores = Collections.synchronizedMap(HashMap<String, Color>())

    fun naMemoria(id: String): Bitmap? = cache.get(id)

    suspend fun carrega(ctx: Context, m: Musica, tamanho: Int = 512): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(m.id)?.let { return@withContext it }
        if (m.id in semCapa) return@withContext null
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(ctx, m.uri)
            val bytes = r.embeddedPicture
            if (bytes == null) {
                // Vídeo sem capa: usa um quadro aos 10 s como capa
                val quadro = if (m.video) r.getScaledFrameAtTime(10_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, tamanho, tamanho) else null
                if (quadro == null) { semCapa += m.id; return@withContext null }
                val lado = minOf(quadro.width, quadro.height)
                return@withContext Bitmap.createBitmap(quadro, (quadro.width - lado) / 2, (quadro.height - lado) / 2, lado, lado)
                    .also { cache.put(m.id, it) }
            }
            // Lê só o tamanho primeiro, para decodificar já reduzida (economiza memória)
            val medida = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medida)
            var escala = 1
            while (medida.outWidth / (escala * 2) >= tamanho) escala *= 2
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = escala })
                ?: return@withContext null
            // A miniatura do YouTube é 16:9: recorta o quadrado do meio
            val lado = minOf(bmp.width, bmp.height)
            val quadrada = Bitmap.createBitmap(bmp, (bmp.width - lado) / 2, (bmp.height - lado) / 2, lado, lado)
            cache.put(m.id, quadrada)
            quadrada
        } catch (e: Exception) {
            semCapa += m.id
            null
        } finally {
            r.release()
        }
    }

    /** Cor "de reserva", sempre a mesma para o mesmo ID. */
    fun corPadrao(id: String): Color = Color.hsl((id.hashCode().absoluteValue % 360).toFloat(), 0.45f, 0.26f)

    /** Cor de fundo da tela "Tocando": a cor mais viva da capa, escurecida para o texto branco ficar legível. */
    suspend fun cor(ctx: Context, m: Musica): Color {
        cores[m.id]?.let { return it }
        val bmp = carrega(ctx, m) ?: return corPadrao(m.id).also { cores[m.id] = it }
        val cor = withContext(Dispatchers.Default) {
            val p = Palette.from(bmp).maximumColorCount(16).generate()
            val sw = p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch
            if (sw == null) corPadrao(m.id) else {
                val hsl = FloatArray(3)
                ColorUtils.colorToHSL(sw.rgb, hsl)
                Color.hsl(hsl[0], minOf(0.75f, hsl[1] * 1.3f + 0.1f), (hsl[2] * 0.6f).coerceIn(0.2f, 0.32f))
            }
        }
        cores[m.id] = cor
        return cor
    }
}

@Composable
fun Capa(m: Musica, modifier: Modifier = Modifier, canto: Dp = 8.dp, redonda: Boolean = false) {
    val ctx = LocalContext.current
    val bmp by produceState(Capas.naMemoria(m.id), m.id) { value = Capas.carrega(ctx, m) }
    val forma = if (redonda) CircleShape else RoundedCornerShape(canto)
    val base = Capas.corPadrao(m.id)
    Box(
        modifier
            .clip(forma)
            .background(Brush.linearGradient(listOf(base.copy(alpha = 1f), Color(0xFF0B1220)))),
    ) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(
                Icons.Rounded.MusicNote, null,
                Modifier.align(Alignment.Center).fillMaxSize(0.42f),
                tint = Color.White.copy(alpha = 0.55f),
            )
        }
    }
}
