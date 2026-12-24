package ai.bruninha.app.casa

import ai.bruninha.app.base.RespostaCasa
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ReservasTest {
    @Test fun filaSemRepetirNemLocal() {
        assertEquals(
            listOf("conversation.a", "conversation.b"),
            Reservas.fila("conversation.a", " conversation.b, conversation.a,conversation.home_assistant, ,homeassistant"),
        )
        assertEquals(emptyList<String>(), Reservas.fila("conversation.home_assistant", ""))
    }

    private fun tentar(vararg respostas: RespostaCasa): Pair<RespostaCasa, List<String>> {
        val chamados = mutableListOf<String>()
        val r = runBlocking {
            Reservas.tentar(listOf("a", "b", "c")) {
                chamados += it
                respostas[chamados.size - 1]
            }
        }
        return r to chamados
    }

    @Test fun soPassaQuandoNadaFoiFeito() {
        val ok = RespostaCasa.Respondeu("Feito.", true)
        assertEquals(ok to listOf("a", "b"), tentar(RespostaCasa.NaoEntendeu, ok))
        assertEquals(RespostaCasa.NaoEntendeu to listOf("a", "b", "c"), tentar(RespostaCasa.NaoEntendeu, RespostaCasa.NaoEntendeu, RespostaCasa.NaoEntendeu))
    }

    @Test fun naDuvidaNaoRepete() {
        listOf(
            RespostaCasa.SemConfirmacao, RespostaCasa.Respondeu("Liguei.", false), RespostaCasa.NaoConectou,
            RespostaCasa.ChaveRecusada, RespostaCasa.Bloqueado,
        ).forEach { assertEquals(it to listOf("a"), tentar(it)) }
    }
}
