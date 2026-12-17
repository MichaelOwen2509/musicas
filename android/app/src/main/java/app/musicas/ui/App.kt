package app.musicas.ui

import android.net.Uri
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.musicas.dados.canais
import app.musicas.ui.telas.*

private data class Aba(val rota: String, val nome: String, val icone: ImageVector)

private val ABAS = listOf(
    Aba("inicio", "Início", Icons.Rounded.Home),
    Aba("buscar", "Buscar", Icons.Rounded.Search),
    Aba("biblioteca", "Biblioteca", Icons.Rounded.LibraryMusic),
)

/** Telas que ocupam tudo: sem barra de abas nem mini player. */
private val TELA_CHEIA = setOf("tocando", "fila", "config")

/**
 * Estrutura geral: as telas (NavHost) + barra de abas + mini player.
 * O NavHost guarda a "pilha" de telas; o gesto de voltar do Android desempilha sozinho.
 */
@Composable
fun App(vm: AppVm) {
    val c = LocalCores.current
    val nav = rememberNavController()
    val entrada by nav.currentBackStackEntryAsState()
    val rota = entrada?.destination?.route
    val musicas by vm.musicas.collectAsStateWithLifecycle()
    val carregou by vm.carregou.collectAsStateWithLifecycle()
    val est by vm.toca.estado.collectAsStateWithLifecycle()
    val pastas by vm.prefs.pastas.collectAsStateWithLifecycle()
    val atual = est.atualId?.let { vm.porId[it] }
    // Aba acesa = a última aba visitada (continua acesa dentro de um canal, por exemplo)
    var abaAtual by rememberSaveable { mutableStateOf("inicio") }
    LaunchedEffect(rota) { if (ABAS.any { it.rota == rota }) abaAtual = rota!! }

    // Toda vez que o app volta para a frente, relê a pasta (o Syncthing pode ter trazido músicas novas)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.recarregar() }

    val acoes = remember(vm) {
        Acoes(
            tocar = { l, i, a -> vm.toca.tocar(l, i, a) },
            aSeguir = { vm.toca.tocarASeguir(it) },
            canal = { nav.navigate("canal/" + Uri.encode(it)) },
        )
    }
    fun abrirAba(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    Scaffold(
        containerColor = c.fundo,
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (rota !in TELA_CHEIA) Column(
                Modifier.background(Brush.verticalGradient(listOf(Color.Transparent, c.fundo.copy(alpha = 0.97f)), endY = 60f)),
            ) {
                if (atual != null) MiniPlayer(atual, est.tocando, vm.toca) { nav.navigate("tocando") }
                NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                    ABAS.forEach { a ->
                        NavigationBarItem(
                            selected = abaAtual == a.rota,
                            onClick = { abrirAba(a.rota) },
                            icon = { Icon(a.icone, null) },
                            label = { Text(a.nome) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = c.texto, selectedTextColor = c.texto,
                                unselectedIconColor = c.sub, unselectedTextColor = c.sub,
                                indicatorColor = c.s2,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(
            nav, startDestination = "inicio", modifier = Modifier.padding(pad),
            enterTransition = { fadeIn(tween(160)) }, exitTransition = { fadeOut(tween(160)) },
        ) {
            composable("inicio") {
                Inicio(musicas, carregou, pastas.isEmpty(), est.atualId, acoes,
                    onAdicionaPasta = vm.prefs::adicionaPasta,
                    onTodas = { nav.navigate("todas") }, onConfig = { nav.navigate("config") },
                    onAbrirTocando = { nav.navigate("tocando") })
            }
            composable("buscar") { Buscar(musicas, est.atualId, acoes) }
            composable("biblioteca") { BibliotecaTela(musicas, est.atualId, acoes) }
            composable("todas") {
                ListaTela("Todas as músicas", "Biblioteca", musicas, est.atualId, acoes, redonda = false,
                    onVoltar = { nav.popBackStack() }, onAbrirTocando = { nav.navigate("tocando") })
            }
            composable("canal/{nome}") { e ->
                val nome = e.arguments?.getString("nome").orEmpty()
                val ms = remember(musicas, nome) { musicas.canais().firstOrNull { it.nome == nome }?.musicas.orEmpty() }
                ListaTela(nome, "Canal", ms, est.atualId, acoes, redonda = true, mostraCanal = false,
                    onVoltar = { nav.popBackStack() }, onAbrirTocando = { nav.navigate("tocando") })
            }
            composable("tocando") {
                if (atual != null) Tocando(atual, est, vm.toca, onFechar = { nav.popBackStack() }, onFila = { nav.navigate("fila") })
                else LaunchedEffect(Unit) { nav.popBackStack() }
            }
            composable("fila") { Fila(est, vm, acoes, onVoltar = { nav.popBackStack() }) }
            composable("config") {
                val amoled by vm.prefs.amoled.collectAsStateWithLifecycle()
                Config(amoled, musicas, pastas, onAmoled = vm.prefs::mudaAmoled,
                    onAdicionaPasta = vm.prefs::adicionaPasta, onRemovePasta = vm.prefs::removePasta,
                    onAtualizar = vm::recarregar, onVoltar = { nav.popBackStack() })
            }
        }
    }
}
