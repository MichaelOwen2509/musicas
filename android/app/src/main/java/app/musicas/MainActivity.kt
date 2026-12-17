package app.musicas

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.musicas.ui.App
import app.musicas.ui.AppVm
import app.musicas.ui.LocalCores
import app.musicas.ui.Tema

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Desenha atrás das barras do sistema (status e gestos), com ícones claros
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            val vm: AppVm = viewModel()
            val amoled by vm.prefs.amoled.collectAsStateWithLifecycle()
            Tema(amoled) {
                Permissao { App(vm) }
            }
        }
    }
}

/** Sem permissão para ler áudio não há o que mostrar: pede uma vez, com um botão. */
@Composable
private fun Permissao(conteudo: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val audio = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val pedir = buildList {
        add(audio)
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.READ_MEDIA_VIDEO)   // opcional: só para tocar o som de .mp4 etc.
            add(Manifest.permission.POST_NOTIFICATIONS) // notificação do player
        }
    }.toTypedArray()
    var liberado by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, audio) == PackageManager.PERMISSION_GRANTED)
    }
    val lancador = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        liberado = r[audio] == true
    }
    // Pede o que faltar (ex.: quem já tinha o app ganha agora o pedido de "vídeos").
    // Se a pessoa negar 2 vezes, o próprio Android para de mostrar o pedido.
    LaunchedEffect(Unit) {
        if (pedir.any { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }) lancador.launch(pedir)
    }

    if (liberado) conteudo()
    else {
        val c = LocalCores.current
        Column(
            Modifier.fillMaxSize().background(c.fundo).padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(72.dp), tint = c.destaque)
            Spacer(Modifier.height(24.dp))
            Button(onClick = { lancador.launch(pedir) }) { Text("Permitir acesso às músicas") }
        }
    }
}
