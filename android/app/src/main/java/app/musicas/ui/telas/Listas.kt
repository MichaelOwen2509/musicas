package app.musicas.ui.telas

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicas.dados.*
import app.musicas.ui.*

/** Linha de um canal (foto redonda = capa da primeira música). */
@Composable
private fun LinhaCanal(k: Canal, onClick: () -> Unit) {
    val c = LocalCores.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Capa(k.musicas.first(), Modifier.size(50.dp), redonda = true)
        Column(Modifier.padding(start = 12.dp)) {
            Text(k.nome, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${k.musicas.size} ${if (k.musicas.size > 1) "músicas" else "música"}", fontSize = 13.sp, color = c.sub)
        }
    }
}

@Composable
fun BibliotecaTela(musicas: List<Musica>, atualId: String?, acoes: Acoes) {
    val c = LocalCores.current
    var aba by rememberSaveable { mutableStateOf("canais") }
    var porNome by rememberSaveable { mutableStateOf(true) }
    val canais = remember(musicas) { musicas.canais() }
    val ordenadas = remember(musicas, porNome) {
        if (porNome) musicas.sortedBy { it.titulo.normaliza() } else musicas // já vem por data
    }
    Column(Modifier.fillMaxSize()) {
        Text("Biblioteca", fontSize = 26.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 14.dp, bottom = 10.dp))
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("canais" to "Canais", "musicas" to "Músicas").forEach { (k, n) ->
                FilterChip(selected = aba == k, onClick = { aba = k }, label = { Text(n) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = c.destaque, selectedLabelColor = Color.White))
            }
            Spacer(Modifier.weight(1f))
            if (aba == "musicas") AssistChip(
                onClick = { porNome = !porNome },
                label = { Text(if (porNome) "Nome" else "Data") },
                leadingIcon = { Icon(Icons.Rounded.SortByAlpha.takeIf { porNome } ?: Icons.Rounded.Schedule, null, Modifier.size(18.dp)) },
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
            if (aba == "canais") items(canais, key = { it.nome }) { k -> LinhaCanal(k) { acoes.canal(k.nome) } }
            else itemsIndexed(ordenadas, key = { _, m -> m.id }) { i, m ->
                LinhaMusica(m, m.id == atualId, acoes, onClick = { acoes.tocar(ordenadas, i, false) })
            }
        }
    }
}

@Composable
fun Buscar(musicas: List<Musica>, atualId: String?, acoes: Acoes) {
    val c = LocalCores.current
    var q by rememberSaveable { mutableStateOf("") }
    val termo = q.normaliza().trim()
    val canais = remember(musicas) { musicas.canais() }
    val achadas = remember(musicas, termo) {
        if (termo.isEmpty()) emptyList()
        else musicas.filter { "${it.titulo} ${it.artista} ${it.canal}".normaliza().contains(termo) }
    }
    val canaisAchados = remember(canais, termo) {
        if (termo.isEmpty()) emptyList() else canais.filter { it.nome.normaliza().contains(termo) }.take(5)
    }
    Column(Modifier.fillMaxSize()) {
        Text("Buscar", fontSize = 26.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.statusBarsPadding().padding(start = 16.dp, top = 14.dp, bottom = 10.dp))
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Rounded.Close, "Limpar") } },
            placeholder = { Text("Música ou canal") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = c.s1, focusedContainerColor = c.s1,
                unfocusedBorderColor = c.linha),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp)) {
            if (canaisAchados.isNotEmpty()) {
                item { TituloSecao("Canais") }
                items(canaisAchados, key = { "c" + it.nome }) { k -> LinhaCanal(k) { acoes.canal(k.nome) } }
            }
            if (achadas.isNotEmpty()) {
                item { TituloSecao("Músicas") }
                itemsIndexed(achadas, key = { _, m -> m.id }) { i, m ->
                    LinhaMusica(m, m.id == atualId, acoes, onClick = { acoes.tocar(achadas, i, false) })
                }
            } else if (termo.isNotEmpty() && canaisAchados.isEmpty()) {
                item { Text("Nada encontrado.", color = c.sub, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(40.dp)) }
            }
        }
    }
}

/** Uma lista (canal ou "todas"): cabeçalho com a cor da capa, botões de tocar e as músicas. */
@Composable
fun ListaTela(
    nome: String, tipo: String, musicas: List<Musica>, atualId: String?, acoes: Acoes, redonda: Boolean,
    onVoltar: () -> Unit, onAbrirTocando: () -> Unit, mostraCanal: Boolean = true,
) {
    val c = LocalCores.current
    val ctx = LocalContext.current
    val primeira = musicas.firstOrNull()
    val cor by produceState(primeira?.let { Capas.corPadrao(it.id) } ?: c.s2, primeira?.id) {
        primeira?.let { value = Capas.cor(ctx, it) }
    }
    val corAnim by animateColorAsState(cor, label = "cor")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(corAnim, c.fundo)))) {
                TopoVoltar("", onVoltar)
                if (primeira != null) Capa(primeira, Modifier.align(Alignment.CenterHorizontally).size(196.dp), canto = 10.dp, redonda = redonda)
                Column(Modifier.padding(16.dp, 18.dp, 16.dp, 8.dp)) {
                    Text(nome, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("$tipo · ${musicas.size} músicas · ${duracaoTotal(musicas)}", fontSize = 13.5.sp,
                        color = Color.White.copy(alpha = 0.72f), modifier = Modifier.padding(top = 6.dp))
                    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { acoes.tocar(musicas, -1, true); onAbrirTocando() }) {
                            Icon(Icons.Rounded.Shuffle, "Aleatório", Modifier.size(28.dp))
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier.size(56.dp).clip(CircleShape).background(c.destaque)
                                .clickable { acoes.tocar(musicas, 0, false); onAbrirTocando() },
                            Alignment.Center,
                        ) { Icon(Icons.Rounded.PlayArrow, "Tocar", Modifier.size(32.dp), tint = Color.White) }
                    }
                }
            }
        }
        itemsIndexed(musicas, key = { _, m -> m.id }) { i, m ->
            LinhaMusica(m, m.id == atualId, acoes, onClick = { acoes.tocar(musicas, i, false) }, mostraCanal = mostraCanal)
        }
    }
}
