package ai.bruninha.app.nucleo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaminhoTest {
    private var t = 1000L
    private val caminho = Caminho { t }
    private fun etapas() = caminho.estado.value.etapas

    @Test fun etapasComTempoEResultado() {
        val turno = caminho.comecar(porVoz = true, quem = "Android", msOuvindo = 800)
        caminho.etapa(TipoEtapa.CASA, "Frases da casa", { _: Boolean -> Resultado.PASSOU }) { t += 40; false }
        caminho.etapa(TipoEtapa.MODELO, "empresa/modelo-x") { t += 1500 }
        caminho.fim(turno)
        assertEquals(listOf("Android", "Frases da casa", "modelo-x"), etapas().map { it.nome })
        assertEquals(listOf(Resultado.OK, Resultado.PASSOU, Resultado.OK), etapas().map { it.resultado })
        assertEquals(listOf(800L, 40L, 1500L), etapas().map { it.ms })
        assertEquals(false, caminho.estado.value.andando)
        assertEquals("1,5 s", Caminho.tempo(1500))
    }

    @Test fun erroMarcaESobe() {
        caminho.comecar(porVoz = false)
        val subiu = runCatching { caminho.etapa<Unit>(TipoEtapa.MODELO, "x") { error("falhou") } }.isFailure
        assertTrue(subiu)
        assertEquals(Resultado.ERRO, etapas().last().resultado)
    }

    @Test fun pedidoAntigoNaoMexeNoNovo() {
        val velho = caminho.comecar(porVoz = false)
        val marca = caminho.abrir(TipoEtapa.CASA, "a")
        caminho.comecar(porVoz = false)
        caminho.fechar(marca, Resultado.ERRO)
        caminho.fim(velho)
        assertEquals(1, etapas().size)
        assertTrue(caminho.estado.value.andando)
    }

    @Test fun semEtapasViraRespostaDiretaEDepoisNaoAbreMais() {
        caminho.fim(caminho.comecar(porVoz = false))
        assertEquals(TipoEtapa.REGRA, etapas().last().tipo)
        assertNull(caminho.abrir(TipoEtapa.CASA, "tarde"))
    }

    @Test fun limiteDeEtapas() {
        caminho.comecar(porVoz = false)
        repeat(20) { caminho.fechar(caminho.abrir(TipoEtapa.CELULAR, "a$it")) }
        assertEquals(Caminho.MAXIMO, etapas().size)
    }

    @Test fun acoesDaMaisNovaParaAMaisAntiga() {
        val m = listOf(
            Mensagem(0, Origem.PESSOA, "um"), Mensagem(1, Origem.CASA, "feito"),
            Mensagem(2, Origem.APP, "parei"), Mensagem(3, Origem.PESSOA, "dois"),
        )
        assertEquals(listOf(Acao("dois", "", null), Acao("", "parei", Origem.APP), Acao("um", "feito", Origem.CASA)), ultimasAcoes(m))
        assertEquals(1, ultimasAcoes(m, 1).size)
    }
}
