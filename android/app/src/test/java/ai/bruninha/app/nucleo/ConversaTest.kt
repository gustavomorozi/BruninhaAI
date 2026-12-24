package ai.bruninha.app.nucleo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversaTest {
    @Test fun calaSoComAFraseInteira() {
        for (f in listOf("para", "Pare!", "Chega.", "silêncio", "Edith, para", "ok, chega", "para, por favor", "cala a boca, Edith"))
            assertTrue(f, Conversa.mandaCalar(f, "Edith"))
        for (f in listOf("para que serve isso?", "para a música", "espera chegar a noite", "liga a luz"))
            assertFalse(f, Conversa.mandaCalar(f, "Edith"))
    }

    @Test fun conversaNovaEMeEscuta() {
        for (f in listOf("nova conversa", "Edith, começar uma nova conversa", "esquece essa conversa")) assertTrue(f, Conversa.querNova(f, "Edith"))
        assertFalse(Conversa.querNova("esquece que eu gosto de café", "Edith"))
        for (f in listOf("me escuta", "Edith, me escuta aqui", "fica me ouvindo", "presta atenção em mim")) assertTrue(f, Conversa.pedeEscuta(f, "Edith"))
        assertFalse(Conversa.pedeEscuta("me escuta e liga a luz", "Edith"))
    }

    @Test fun reconhecePergunta() {
        for (f in listOf("Qual luz?", "Achei duas. Qual delas você quer", "Posso ligar também")) assertTrue(f, Conversa.terminaEmPergunta(f))
        assertFalse(Conversa.terminaEmPergunta("Luz ligada."))
        for (f in listOf("Não entendi.", "Desculpe, não entendi. Pode repetir, por favor.")) assertTrue(f, Conversa.pedeRepetir(f))
        assertFalse(Conversa.pedeRepetir("Repita a dose amanhã."))
    }

    @Test fun ordemPelaMetade() {
        for (f in listOf("liga", "desliga o", "Edith, acende a luz do", "por favor, apagar", "põe")) assertTrue(f, Conversa.pelaMetade(f, "Edith"))
        for (f in listOf("liga a luz", "desliga a TV", "que horas são", "abre o app do e-mail", "o que é a")) assertFalse(f, Conversa.pelaMetade(f, "Edith"))
    }
}
