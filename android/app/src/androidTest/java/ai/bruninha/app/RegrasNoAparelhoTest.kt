package ai.bruninha.app

import ai.bruninha.app.ia.limparResposta
import ai.bruninha.app.ia.ocultarSegredos
import ai.bruninha.app.nucleo.Rota
import ai.bruninha.app.seguranca.FiltroTrancas
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** O Android usa outro motor de expressões regulares (ICU): as regras de segurança são conferidas nele também. */
@RunWith(AndroidJUnit4::class)
class RegrasNoAparelhoTest {
    @Test fun trava() {
        for (t in listOf("abre o portão", "abre o portao", "fecha a garagem", "destranca a porta", "abre o por tão", "o da direita", "7 7 7 7", "open the gate")) {
            assertTrue(t, FiltroTrancas().recusa(t, "Bruninha", ""))
        }
        for (t in listOf("liga a luz do quarto", "que horas são", "quanto é 7 vezes 7", "bom dia")) {
            assertFalse(t, FiltroTrancas().recusa(t, "Bruninha", ""))
        }
    }

    @Test fun rotaELimpeza() {
        assertTrue(Rota.pedeCasa("Bruninha, acende a luz"))
        assertFalse(Rota.pedeCasa("quem descobriu o Brasil?"))
        assertEquals("Olá, mundo.", limparResposta("<think>x</think>**Olá**, mundo."))
        assertFalse("1234abc" in ocultarSegredos("minha senha é 1234abc"))
    }
}
