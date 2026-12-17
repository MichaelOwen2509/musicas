package app.musicas

import app.musicas.dados.Titulos
import org.junit.Assert.assertEquals
import org.junit.Test

/** Testes de unidade: rodam no computador (./gradlew test), sem celular. */
class TitulosTest {
    @Test fun tiraLixoDoYoutube() {
        assertEquals("Adele - Hello", Titulos.limpa("Adele - Hello (Official Music Video)"))
        assertEquals("Música", Titulos.limpa("Música [Lyrics] | Canal X"))
    }

    @Test fun separaArtistaETitulo() {
        assertEquals("Adele" to "Hello", Titulos.separa("Adele - Hello (Official Video)", "AdeleVEVO"))
    }

    @Test fun ignoraTracoDentroDeParenteses() {
        val (artista, titulo) = Titulos.separa("Half Alive (From The Hunger Games - The Album)", "Mckenna Grace")
        assertEquals("Mckenna Grace", artista)
        assertEquals("Half Alive (From The Hunger Games - The Album)", titulo)
    }

    @Test fun semTracoArtistaEhOCanal() {
        assertEquals("noangel" to "99", Titulos.separa("99", "noangel"))
    }
}
