package app.musicas.ui.telas

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import app.musicas.dados.Musica
import app.musicas.dados.tempo
import app.musicas.player.Toca
import app.musicas.ui.*

/** Cor da capa da música, com transição suave quando a música troca. */
@Composable
private fun corDaCapa(m: Musica): Color {
    val ctx = LocalContext.current
    val cor by produceState(Capas.corPadrao(m.id), m.id) { value = Capas.cor(ctx, m) }
    return animateColorAsState(cor, label = "cor").value
}

@Composable
fun MiniPlayer(m: Musica, tocando: Boolean, toca: Toca, onAbrir: () -> Unit) {
    val pos by rememberPosicao(toca)
    val est by toca.estado.collectAsState()
    val dur = est.duracaoMs.takeIf { it > 0 } ?: m.duracaoMs
    Box(
        Modifier.padding(horizontal = 8.dp, vertical = 4.dp).fillMaxWidth().height(58.dp)
            .clip(RoundedCornerShape(12.dp)).background(corDaCapa(m)).clickable(onClick = onAbrir),
    ) {
        Row(Modifier.fillMaxSize().padding(start = 7.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Capa(m, Modifier.size(44.dp), canto = 7.dp)
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(m.titulo, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(m.artista, fontSize = 12.5.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = toca::playPause) {
                Icon(if (tocando) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Tocar ou pausar", Modifier.size(30.dp))
            }
        }
        // linha fina de progresso embaixo
        Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp).fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f).background(Color.White))
        }
    }
}

@Composable
fun Tocando(m: Musica, est: Toca.Estado, toca: Toca, onFechar: () -> Unit, onFila: () -> Unit) {
    val c = LocalCores.current
    val cor = corDaCapa(m)
    val pos by rememberPosicao(toca)
    val dur = est.duracaoMs.takeIf { it > 0 } ?: m.duracaoMs
    var arrastando by remember { mutableStateOf<Float?>(null) } // enquanto o dedo está na barra

    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to cor, 0.8f to c.fundo))
            .systemBarsPadding()
            .padding(horizontal = 22.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(56.dp).offset(x = (-12).dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onFechar) { Icon(Icons.Rounded.KeyboardArrowDown, "Fechar", Modifier.size(32.dp)) }
            Text(m.canal, fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
        }
        Spacer(Modifier.weight(0.6f))
        Capa(m, Modifier.fillMaxWidth().aspectRatio(1f), canto = 14.dp)
        Spacer(Modifier.weight(1f))
        Text(m.titulo, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(m.artista, fontSize = 15.sp, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp))

        Slider(
            value = arrastando ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
            onValueChange = { arrastando = it },
            onValueChangeFinished = { arrastando?.let { toca.busca((it * dur).toLong()) }; arrastando = null },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f)),
            modifier = Modifier.padding(top = 14.dp),
        )
        Row(Modifier.fillMaxWidth()) {
            val mostra = arrastando?.let { (it * dur).toLong() } ?: pos
            Text(tempo(mostra), fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
            Spacer(Modifier.weight(1f))
            Text(tempo(dur), fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
        }

        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = toca::alternaAleatorio) {
                Icon(Icons.Rounded.Shuffle, "Aleatório", tint = if (est.aleatorio) c.destaque else Color.White)
            }
            IconButton(onClick = toca::anterior, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(40.dp)) }
            Box(Modifier.size(70.dp).clip(CircleShape).background(Color.White).clickable(onClick = toca::playPause), Alignment.Center) {
                Icon(if (est.tocando) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Tocar ou pausar",
                    Modifier.size(38.dp), tint = Color(0xFF0B1220))
            }
            IconButton(onClick = toca::proxima, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Próxima", Modifier.size(40.dp)) }
            IconButton(onClick = toca::alternaRepetir) {
                Icon(if (est.repetir == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repetir",
                    tint = if (est.repetir == Player.REPEAT_MODE_OFF) Color.White else c.destaque)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.End) {
            IconButton(onClick = onFila) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Fila") }
        }
    }
}

@Composable
fun Fila(est: Toca.Estado, vm: AppVm, acoes: Acoes, onVoltar: () -> Unit) {
    val c = LocalCores.current
    val atual = est.atualId?.let { vm.porId[it] }
    LazyColumn(Modifier.fillMaxSize().background(c.fundo), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { TopoVoltar("Fila", onVoltar) }
        if (atual != null) {
            item { TituloSecao("Tocando agora") }
            item { LinhaMusica(atual, true, acoes, onClick = {}) }
        }
        val depois = est.fila.drop(est.indice + 1)
        if (depois.isNotEmpty()) item { TituloSecao("A seguir · ${depois.size}") }
        itemsIndexed(depois, key = { k, id -> "$k-$id" }) { k, id ->
            val m = vm.porId[id] ?: return@itemsIndexed
            val indice = est.indice + 1 + k
            Row(
                Modifier.fillMaxWidth().clickable { vm.toca.irPara(indice) }.padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Capa(m, Modifier.size(50.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(m.titulo, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(m.artista, fontSize = 13.sp, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.toca.remove(indice) }) { Icon(Icons.Rounded.Close, "Tirar da fila", tint = c.sub) }
            }
        }
    }
}
