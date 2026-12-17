package app.musicas.ui.telas

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicas.dados.Musica
import app.musicas.dados.canais
import app.musicas.dados.duracaoTotal
import app.musicas.ui.*
import java.util.Calendar

@Composable
fun Inicio(
    musicas: List<Musica>, carregou: Boolean, semPastas: Boolean, atualId: String?, acoes: Acoes,
    onAdicionaPasta: (app.musicas.dados.Pasta) -> Unit,
    onTodas: () -> Unit, onConfig: () -> Unit, onAbrirTocando: () -> Unit,
) {
    val c = LocalCores.current
    val hora = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val ola = when { hora < 12 -> "Bom dia"; hora < 18 -> "Boa tarde"; else -> "Boa noite" }
    val novas = remember(musicas) { musicas.take(15) } // já vem da mais nova para a mais antiga
    val canais = remember(musicas) { musicas.canais().take(12) }
    val escolher = rememberEscolherPasta(onAdicionaPasta)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ola, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = onConfig) { Icon(Icons.Rounded.Settings, "Configurações") }
            }
        }
        if (carregou && musicas.isEmpty()) {
            item {
                // Sem pasta: convida a escolher. Com pasta mas vazia: avisa e deixa abrir as configurações.
                Column(Modifier.fillMaxWidth().padding(top = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(if (semPastas) Icons.Rounded.FolderOpen else Icons.Rounded.MusicOff, null, Modifier.size(64.dp), tint = c.sub)
                    Spacer(Modifier.height(12.dp))
                    if (semPastas) Button(onClick = escolher) { Text("Escolher pasta de músicas") }
                    else {
                        Text("Nenhuma música nas pastas escolhidas", color = c.sub)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = onConfig) { Text("Pastas de músicas") }
                    }
                }
            }
            return@LazyColumn
        }
        item {
            // Cartão de destaque: tocar a biblioteca inteira em ordem aleatória
            Row(
                Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF1C3260), Color(0xFF132042))))
                    .clickable { acoes.tocar(musicas, -1, true); onAbrirTocando() }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Tudo aleatório", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("${musicas.size} músicas · ${duracaoTotal(musicas)}", fontSize = 13.sp, color = c.sub)
                }
                Box(Modifier.size(52.dp).clip(CircleShape).background(c.destaque), Alignment.Center) {
                    Icon(Icons.Rounded.Shuffle, "Tocar tudo aleatório", tint = Color.White)
                }
            }
        }
        item {
            TituloSecao("Adicionadas recentemente")
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(novas, key = { _, m -> m.id }) { i, m ->
                    Column(Modifier.width(140.dp).clickable { acoes.tocar(novas, i, false) }) {
                        Capa(m, Modifier.size(140.dp), canto = 10.dp)
                        Text(m.titulo, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp),
                            color = if (m.id == atualId) c.destaque else c.texto)
                        Text(m.artista, fontSize = 12.5.sp, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        item {
            TituloSecao("Canais")
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                items(canais, key = { it.nome }) { k ->
                    Column(Modifier.width(120.dp).clickable { acoes.canal(k.nome) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Capa(k.musicas.first(), Modifier.size(120.dp), redonda = true)
                        Text(k.nome, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp))
                        Text("${k.musicas.size} músicas", fontSize = 12.5.sp, color = c.sub)
                    }
                }
            }
        }
        item {
            TituloSecao("Biblioteca")
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onTodas).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).background(c.s2), Alignment.Center) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = c.destaque)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Todas as músicas", fontSize = 15.sp)
                    Text("${musicas.size} músicas", fontSize = 13.sp, color = c.sub)
                }
            }
        }
    }
}
