package ai.bruninha.app.seguranca

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Só código: nenhuma casa participa. "Abacaxi" é inventada. */
class PassePortaoTest {
    @Test fun soAFraseInteiraPassa() {
        assertEquals("abrir o portão esquerdo abacaxi", PassePortao.completa("Edith, abrir o portão esquerdo abacaxi.", "Edith"))
        assertEquals("fecha portão lado direito, abacaxi azul", PassePortao.completa("fecha portão lado direito, abacaxi azul", "Edith"))
        for (f in listOf(
            "abre o portão", "abre o portão esquerdo", "abre o portão abacaxi", "portão esquerdo abacaxi", "abacaxi", "o esquerdo",
            "não abre o portão esquerdo abacaxi", "abre o portão esquerdo abacaxi?", "abre os portões esquerdo abacaxi",
            "abre o portão esquerdo e o direito abacaxi", "abre e fecha o portão esquerdo abacaxi",
            "abre a porta esquerda abacaxi", "abre a garagem esquerda abacaxi", "quando eu chegar abre o portão esquerdo abacaxi",
            "abre o portão esquerdo com a palavra", "abre o portão esquerdo uma coisa muito longa mesmo aqui",
        )) assertNull(f, PassePortao.completa(f, "Edith"))
    }

    @Test fun citarOuPedir() {
        assertTrue(PassePortao.cita("os portões") && PassePortao.pede("abre o portão"))
        assertFalse(PassePortao.cita("liga a luz") || PassePortao.pede("o portão está aberto"))
        assertTrue(PassePortao.revela("Abacaxi confere, abrindo.", "abrir o portão esquerdo abacaxi"))
        assertFalse(PassePortao.revela("Abrindo o portão esquerdo.", "abrir o portão esquerdo abacaxi"))
    }

    @Test fun cincoErrosTravamPorDezMinutos() {
        var t = 0L
        val passe = PassePortao { t }
        repeat(4) { passe.errou() }
        assertFalse(passe.preso())
        t += 601_000
        passe.errou()
        assertFalse(passe.preso()) // os antigos já não contam
        repeat(4) { passe.errou() }
        assertTrue(passe.preso())
        t += 601_000
        assertFalse(passe.preso())
    }
}
