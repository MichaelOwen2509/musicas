package app.musicas.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Paleta do app. As telas usam LocalCores.current para pegar a cor certa do tema escolhido. */
data class Cores(
    val fundo: Color,
    val s1: Color,      // superfície (cartões, linhas)
    val s2: Color,      // superfície mais clara
    val linha: Color,   // bordas
    val texto: Color,
    val sub: Color,     // texto secundário
    val destaque: Color,
    val perigo: Color,
    val amoled: Boolean,
)

/** Padrão de todos os projetos: azul-escuro. */
val CoresAzul = Cores(
    fundo = Color(0xFF0B1220), s1 = Color(0xFF121C2E), s2 = Color(0xFF172440), linha = Color(0xFF1F2D45),
    texto = Color(0xFFE8EEFB), sub = Color(0xFF8A9BB8), destaque = Color(0xFF4F8CFF), perigo = Color(0xFFFF5D5D),
    amoled = false,
)

/**
 * Preto AMOLED: na tela do A52s cada pixel preto fica APAGADO (não gasta bateria).
 * As superfícies continuam levemente azuladas para não perder a identidade.
 */
val CoresAmoled = CoresAzul.copy(
    fundo = Color.Black, s1 = Color(0xFF0A0F18), s2 = Color(0xFF111A29), linha = Color(0xFF182235),
    amoled = true,
)

val LocalCores = staticCompositionLocalOf { CoresAzul }

@Composable
fun Tema(amoled: Boolean, conteudo: @Composable () -> Unit) {
    val c = if (amoled) CoresAmoled else CoresAzul
    val esquema = darkColorScheme(
        primary = c.destaque, onPrimary = Color.White,
        secondary = c.destaque, onSecondary = Color.White,
        background = c.fundo, onBackground = c.texto,
        surface = c.fundo, onSurface = c.texto,
        surfaceVariant = c.s2, onSurfaceVariant = c.sub,
        surfaceContainer = c.s1, surfaceContainerHigh = c.s2, surfaceContainerHighest = c.s2,
        secondaryContainer = c.s2, onSecondaryContainer = c.texto,
        outline = c.linha, outlineVariant = c.linha,
        error = c.perigo,
    )
    CompositionLocalProvider(LocalCores provides c) {
        MaterialTheme(colorScheme = esquema, content = conteudo)
    }
}
