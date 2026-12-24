package ai.bruninha.app.dados

import ai.bruninha.app.nucleo.Mensagem
import ai.bruninha.app.nucleo.Origem
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.Executor

class GuardaConversaTest {
    private val arquivo = File.createTempFile("conversa", ".json").also { it.delete(); it.deleteOnExit() }
    private var opcoes = AjustesTela(maximo = 10, dias = 2)
    private var t = 1_000_000_000L
    private fun nova() = GuardaConversa(arquivo, { opcoes }, { t }, Executor { it.run() })
    private fun msg(texto: String, bloqueada: Boolean = false) = Mensagem(99, Origem.PESSOA, texto, bloqueada)

    @Test fun guardaEVoltaComOrigemEMarca() {
        val g = nova()
        g.registrar(msg("oi", bloqueada = true))
        g.registrar(Mensagem(100, Origem.CASA, "pronto"))
        assertEquals(listOf(Mensagem(0, Origem.PESSOA, "oi", true), Mensagem(1, Origem.CASA, "pronto", false)), nova().carregar())
    }

    @Test fun respeitaMaximoEDias() {
        val g = nova()
        repeat(15) { g.registrar(msg("m$it")) }
        assertEquals("m5", nova().carregar().first().texto)
        t += 3 * 86_400_000L
        assertTrue(nova().carregar().isEmpty())
    }

    @Test fun desligadoApagaENaoGuarda() {
        val g = nova()
        g.registrar(msg("segredo"))
        opcoes = opcoes.copy(historico = false)
        g.conferir()
        assertFalse(arquivo.exists())
        g.registrar(msg("outro"))
        assertFalse(arquivo.exists())
    }

    @Test fun arquivoEstragadoNaoDerruba() {
        arquivo.writeText("{nada")
        assertTrue(nova().carregar().isEmpty())
    }

    @Test fun ajustesDeTelaForaDaFaixaFicamNoPadrao() {
        val o = JSONObject().put("maximo", 100000).put("dias", -1).put("lugar", "LUA").put("tamanho", "GRANDE")
        assertEquals(AjustesTela(tamanho = TamanhoRede.GRANDE), AjustesTela.de(o))
    }
}
