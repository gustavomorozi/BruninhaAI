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
        )) assertTrue(t, Rota.pedeCasa(t))
    }

    @Test fun conversa() {
        for (t in listOf(
            "quem descobriu o Brasil?", "me conta uma piada", "me ligue com alguém famoso da história", "qual é a música mais ouvida do mundo e por que",
            "como funciona um ar condicionado?", "o que é a luz?",
            "por que o céu é azul", "quanto é 7 vezes 8", "bom dia", "me conta a história da televisão",
            "escreve um poema sobre a luz do sol",
        )) assertFalse(t, Rota.pedeCasa(t))
    }
}
