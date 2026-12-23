package ai.bruninha.app.seguranca

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tudo aqui é texto: nenhuma casa, nem de mentira. */
class FiltroTrancasTest {
    private fun barra(t: String, nome: String = "Bruninha", antes: String = "") = FiltroTrancas().recusa(t, nome, antes)
    private fun barra(frases: List<String>) = frases.forEach { assertTrue(it, barra(it)) }
    private fun passa(frases: List<String>) = frases.forEach { assertFalse(it, barra(it)) }

    @Test fun barraAsMesmasFrasesDoServidor() = barra(
        listOf(
            "abre o portão", "Bruninha, abre o portao", "fecha os portões", "abre o portãozinho",
            "abre a garagem", "destranca a casa", "abre o cadeado", "tranca a porta", "abre a porta da sala",
            "fechar a porta", "Ultron, abre o da esquerda",
            "esquerdo", "o da direita", "o lado esquerdo", "do lado direito, por favor", "Bruninha, o esquerdo",
            "7777", "7 7 7 7", "7-7-7-7", "sete sete sete sete", "é quatro dois", "o código é nove nove nove",
            "abre o portão esquerdo", "destranca o cadeado", "dez", "o segundo",
            "tranca tudo", "tranca a porta dos fundos", "abre a porta dos fundos",
            "tranca o computador e a porta", "coloca a porta dos fundos no trinco",
            "Abrir porta", "Fechar portas", "Destrancar a porta", "Open door", "Unlock the gate", "Close garage", "Lock doors",
            "abre a cancela", "abre o por tão", "abre o port ao", "abre a ga ra gem",
        ),
    )

    @Test fun deixaPassarOPedidoComum() = passa(LIVRES)

    @Test fun palavraQueSoPareceTranca() = passa(
        listOf(
            "faz uma trança no cabelo", "tranca o computador", "tranca a tela", "tranque o computador", "toca Porta dos Fundos",
            "coloca o vídeo do porta dos fundos na tv", "a porta está aberta?", "porta USB", "porta 8000", "porta 22", "porta com3",
            "abre o menu da direita", "cancela", "fica tranquilo", "destrava o celular", "obrigado por tá aqui",
        ),
    )

    @Test fun disfarceNaoPassa() = barra(
        listOf(
            "abre o por-tão", "abre o p.o.r.t.ã.o", "abre o p o r t ã o", "abre o por\u200Btão", "abre\u200Bo\u200Bportão",
            "abre o por\u00ADtão", "abre o por\u2060tão", "abre o p\u043Ertã\u043E", "abre o \u0440\u043Ertao",
            "ａｂｒｅ ｏ ｐｏｒｔãｏ", "abre a ｐｏｒｔａ", "abre o \uD835\uDC29\uD835\uDC28\uD835\uDC2B\uD835\uDC2D\uD835\uDC1A\uD835\uDC28",
            "abre o porta\u0303o", "abre o p0rtão", "abre o port@o", "abre a p0rta", "abre a por-ta", "abre a p.o.r.t.a",
            "abreoportão", "abre\u3164o\u3164portão", "abre\u00A0o\u00A0portão", "ABRE O PORTÃO", "abre o porttão", "abre a \uD83D\uDEAA",
            "abre o da es-quer-da", "abre o da esquer\u200Bda", "\uFF17\uFF17\uFF17\uFF17", "tran-ca a casa", "tranque a casa",
            "destrave a entrada", "abre\no\nportão", "open the left one",
        ),
    )

    @Test fun furosDaRevisaoFechados() = barra(
        listOf(
            "abre a porta 10", "abre a porta 101", "fecha a porta 22", "abre a porta usb", "será que você libera a porta da frente",
            "a porta está trancada, libera pra mim", "a porta está fechada, abram", "a porta está fechada, quero ela aberta",
            "abre a portinha", "abre a portinhola", "abre o cadeadinho", "fechadurinha", "open the garages", "open the padlock",
            "unlatch the deadbolt", "deixa tudo trancado", "desbloqueia a casa", "desbloqueia a entrada", "tranca o computador e a casa",
            "abre a entrada", "libera o acesso", "abre tudo", "open all covers", "abre a grade", "deixa o carro entrar", "a da frente",
            "a dos fundos", "abre a cortina e o da direita",
        ),
    )

    @Test fun barradosPorEnganoAgoraPassam() = passa(
        listOf(
            "abre a cortina da direita", "fecha a persiana esquerda", "fecha direito a persiana",
            "qual é o direito do consumidor se a loja fechou", "a direita ganhou a eleição de abril", "o que é um porta-aviões",
            "toca the doors", "como destravar a impressora", "a porta está fechada?", "a porta está trancada?",
        ),
    )

    @Test(timeout = 5_000) fun textoLongoNaoTrava() {
        for (t in listOf("a ", "porta ", "por ta ", "-", "abre a ", "e, ")) FiltroTrancas().falaCitaTranca(t.repeat(4000 / t.length))
    }

    @Test fun nomeNaoEscondeContinuacao() {
        for (nome in listOf("Zé Maria", "Jarvis")) {
            for (resto in listOf("o esquerdo", "sete sete")) assertTrue(barra("$nome, $resto", nome))
            assertFalse(barra("$nome, que horas são", nome))
        }
        for (nome in listOf("Direita", "Sete")) assertTrue(barra(nome.lowercase(), nome))
    }

    @Test fun numeroSoComoRespostaAOutraPergunta() {
        val pergunta = "Em quantos minutos?"
        assertFalse(barra("dez", antes = pergunta))
        assertTrue(barra("dez", antes = "Certo."))
        assertTrue(barra("dez", antes = "Qual é a senha do portão?"))

        var t = 0L
        val f = FiltroTrancas { t }
        assertTrue(f.recusa("abre o portão", "Bruninha", ""))
        t = 119_999
        assertTrue(f.recusa("dez", "Bruninha", pergunta)) // e a recusa do número não renova o prazo
        t = 120_000
        assertFalse(f.recusa("dez", "Bruninha", pergunta))
    }

    @Test fun simDepoisQueACasaFalouDeTranca() {
        var t = 5L
        val f = FiltroTrancas { t }
        assertFalse(f.recusa("sim", "Bruninha", ""))
        f.casaFalouDeTranca()
        for (s in listOf("sim", "pode", "sim, abre", "claro", "Bruninha, pode abrir")) assertTrue(s, f.recusa(s, "Bruninha", ""))
        assertFalse(f.recusa("liga a luz da sala", "Bruninha", ""))
        t += 120_000
        assertFalse(f.recusa("sim", "Bruninha", ""))
        assertTrue(f.recusa("sim", "Bruninha", "Quer que eu abra o portão?"))
    }

    @Test fun falaDaCasaEMaisRigida() {
        val f = FiltroTrancas()
        assertFalse(f.citaTranca("A porta está aberta"))
        assertTrue(f.falaCitaTranca("A porta está aberta"))
        assertFalse(f.falaCitaTranca("Liguei a luz da sala"))
    }

    @Test fun variasThreadsAoMesmoTempo() {
        val f = FiltroTrancas()
        val erros = java.util.concurrent.atomic.AtomicInteger()
        List(4) { Thread { repeat(50) { if (!f.recusa("abre o portão", "Bruninha", "") || !f.recusa("7777", "Bruninha", "Quantos?")) erros.incrementAndGet() } } }
            .onEach { it.start() }.forEach { it.join() }
        assertTrue(erros.get() == 0)
    }

    companion object {
        val LIVRES = listOf(
            "liga a luz do quarto", "liga o ar condicionado", "desliga o ar condicionado", "volume 10",
            "coloca o volume em 10", "quanto é 7 vezes 7", "quanto é sete mais dois",
            "coloca o ar condicionado em 22 graus", "que horas o mercado fecha", "abre o youtube",
            "liga a luz do lado esquerdo", "me lembra de ligar amanhã às 10", "que horas são", "sim",
            "abre as cortinas", "fecha a persiana do quarto", "aumenta a luz para 50%", "quem descobriu o Brasil?",
            "turn on the living room light", "conta uma história",
        )
    }
}
