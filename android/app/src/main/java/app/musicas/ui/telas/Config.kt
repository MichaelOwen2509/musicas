package app.musicas.ui.telas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musicas.dados.Musica
import app.musicas.dados.Pasta
import app.musicas.dados.canais
import app.musicas.ui.*

@Composable
fun Config(
    amoled: Boolean, musicas: List<Musica>, pastas: List<Pasta>,
    onAmoled: (Boolean) -> Unit, onAdicionaPasta: (Pasta) -> Unit, onRemovePasta: (Pasta) -> Unit,
    onAtualizar: () -> Unit, onVoltar: () -> Unit,
) {
    val c = LocalCores.current
    val escolher = rememberEscolherPasta(onAdicionaPasta)
    Column(Modifier.fillMaxSize().background(c.fundo).verticalScroll(rememberScrollState())) {
        TopoVoltar("Configurações", onVoltar)
        TituloSecao("Tema")
        OpcaoTema("Azul-escuro", CoresAzul.fundo, !amoled) { onAmoled(false) }
        OpcaoTema("Preto AMOLED", CoresAmoled.fundo, amoled) { onAmoled(true) }

        TituloSecao("Pastas de músicas")
        pastas.forEach { p ->
            val qtd = musicas.count { it.pasta == p }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(c.s2), Alignment.Center) { Icon(Icons.Rounded.Folder, null, tint = c.destaque) }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(p.nome, fontSize = 15.sp)
                    Text("${p.descricao} · $qtd músicas", fontSize = 12.5.sp, color = c.sub)
                }
                IconButton(onClick = { onRemovePasta(p) }) { Icon(Icons.Rounded.Close, "Remover pasta", tint = c.sub) }
            }
        }
        Row(Modifier.fillMaxWidth().clickable(onClick = escolher).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(c.s2), Alignment.Center) { Icon(Icons.Rounded.CreateNewFolder, null) }
            Text("Adicionar pasta", fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp))
        }

        TituloSecao("Biblioteca")
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${musicas.size} músicas · ${musicas.canais().size} canais", color = c.sub, fontSize = 14.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onAtualizar) { Icon(Icons.Rounded.Refresh, "Atualizar") }
        }
    }
}

@Composable
private fun OpcaoTema(nome: String, cor: Color, marcado: Boolean, onClick: () -> Unit) {
    val c = LocalCores.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(cor).border(2.dp, c.linha, CircleShape))
        Text(nome, fontSize = 15.sp, modifier = Modifier.weight(1f).padding(start = 14.dp))
        RadioButton(selected = marcado, onClick = onClick)
    }
}
