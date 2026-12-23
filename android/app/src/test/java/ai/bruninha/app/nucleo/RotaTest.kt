package ai.bruninha.app.nucleo

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RotaTest {
    @Test fun pedidosDaCasa() {
        for (t in listOf(
            "liga a luz da sala", "Bruninha, desliga o ar condicionado", "acende tudo", "apaga a TV por favor",
            "coloca o ar em 22 graus", "a luz do quarto está ligada?", "ligue o trequinho novo", "aumenta o volume da tv",
            "me explica buracos negros e apaga a luz", "ativa o modo cinema", "turn on the kitchen light", "abre a cortina",
            "você pode ligar o ventilador?", "Quero que você desligue a cafeteira",
            "abaixa o volume", "pausa a música", "fecha a janela", "esquenta o quarto", "está frio na sala?", "toca uma música",
            "deixa a luz mais fraca porque o bebê dormiu", "abaixa o ar porque tá frio", "aumenta o volume", "fecha as janelas",
            "escurece a sala", "silencia a tv", "ei, oi, agora apaga a luz",
        )) assertTrue(t, Rota.pedeCasa(t))
        for (t in listOf("Bruninha apaga tudo", "oi Bruninha desliga tudo por favor", "Bruninha, liga o trequinho")) {
            assertTrue(t, Rota.pedeCasa(t, "Bruninha"))
        }
    }

    @Test(timeout = 5_000) fun textoRepetidoNaoTrava() {
        for (t in listOf("ei, ", "e ", "a, ", "por favor ", "agora")) Rota.pedeCasa(t.repeat(1000 / t.length) + "tudo bem", "Bruninha")
    }

    @Test fun conversa() {
        for (t in listOf(
            "quem descobriu o Brasil?", "me conta uma piada", "me ligue com alguém famoso da história", "qual é a música mais ouvida do mundo e por que",
            "como funciona um ar condicionado?", "o que é a luz?",
            "por que o céu é azul", "quanto é 7 vezes 8", "bom dia", "me conta a história da televisão",
            "escreve um poema sobre a luz do sol", "qual a velocidade da luz", "qual é a melhor tv para comprar", "me liga amanhã",
        )) assertFalse(t, Rota.pedeCasa(t))
    }
}
