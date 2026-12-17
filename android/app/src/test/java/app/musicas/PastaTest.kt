package app.musicas

import app.musicas.dados.Pasta
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PastaTest {
    private val musicas = Pasta("external_primary", "Music/Musicas/")

    @Test fun subpastaDeCanalEntra() = assertTrue(musicas.contem("external_primary", "Music/Musicas/Manual do Mundo/"))
    @Test fun maiusculaNaoImporta() = assertTrue(musicas.contem("external_primary", "music/musicas/X/"))
    @Test fun pastaVizinhaNaoEntra() = assertFalse(musicas.contem("external_primary", "Music/MusicasVelhas/"))
    @Test fun outroVolumeNaoEntra() = assertFalse(musicas.contem("1a2b-3c4d", "Music/Musicas/X/"))
    @Test fun raizPegaTudoDoVolume() = assertTrue(Pasta("external_primary", "").contem("external_primary", "Download/"))
    @Test fun ocultaDetectada() = assertTrue(Pasta("external_primary", "Music/.escondida/").oculta)
}
