package app.musicas.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicas.dados.Musica
import app.musicas.player.Toca
import kotlinx.coroutines.delay

/** Ações que várias telas usam: evita passar 5 parâmetros soltos para todo lado. */
class Acoes(
    val tocar: (lista: List<Musica>, inicio: Int, aleatorio: Boolean) -> Unit,
    val aSeguir: (Musica) -> Unit,
    val canal: (String) -> Unit,
)

/** Topo com a seta de voltar no canto superior esquerdo (padrão de todos os projetos). */
@Composable
fun TopoVoltar(titulo: String, onVoltar: () -> Unit, acoes: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onVoltar) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar") }
        Text(titulo, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
        acoes()
    }
}

@Composable
fun TituloSecao(texto: String, modifier: Modifier = Modifier, direita: @Composable () -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 24.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(texto, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        direita()
    }
}

/** Uma linha de música: capa, título (azul se for a que está tocando), artista e menu. */
@Composable
fun LinhaMusica(m: Musica, atual: Boolean, acoes: Acoes, onClick: () -> Unit, mostraCanal: Boolean = true) {
    val c = LocalCores.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Capa(m, Modifier.size(50.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(m.titulo, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (atual) c.destaque else c.texto, fontWeight = if (atual) FontWeight.SemiBold else FontWeight.Normal)
            Text(m.artista, fontSize = 13.sp, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Opções", tint = c.sub) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = c.s2) {
                DropdownMenuItem(text = { Text("Tocar a seguir") }, onClick = { menu = false; acoes.aSeguir(m) })
                if (mostraCanal) DropdownMenuItem(text = { Text("Ir para o canal") }, onClick = { menu = false; acoes.canal(m.canal) })
            }
        }
    }
}

/** Posição da música atual, atualizada 4 vezes por segundo enquanto a tela está visível. */
@Composable
fun rememberPosicao(toca: Toca): State<Long> = produceState(toca.posicao(), toca) {
    while (true) {
        value = toca.posicao()
        delay(250)
    }
}

/**
 * Abre o seletor de pastas do Android e devolve a pasta escolhida em [onEscolhida].
 * Só aceita pastas do próprio aparelho (memória interna ou cartão SD) e que não sejam ocultas,
 * porque o índice de mídia do Android não enxerga as outras.
 */
@Composable
fun rememberEscolherPasta(onEscolhida: (app.musicas.dados.Pasta) -> Unit): () -> Unit {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val lancador = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult // cancelou
        val p = app.musicas.dados.Pasta.deUri(uri)
        val erro = when {
            p == null -> "Escolha uma pasta do aparelho"
            p.oculta -> "Pastas ocultas não podem ser usadas para músicas"
            else -> null
        }
        if (erro != null) android.widget.Toast.makeText(ctx, erro, android.widget.Toast.LENGTH_LONG).show()
        else onEscolhida(p!!)
    }
    return { lancador.launch(null) }
}
