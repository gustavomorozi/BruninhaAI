package ai.bruninha.app.voz

import ai.bruninha.app.base.Genero.DESCONHECIDO
import ai.bruninha.app.base.Genero.FEMININA
import ai.bruninha.app.base.Genero.MASCULINA
import org.junit.Assert.assertEquals
import org.junit.Test

class TabelaVozesTest {
    @Test
    fun generoDasVozesDoCelular() {
        for (v in listOf("pt-br-x-afs-local", "pt-BR-x-pte-network", "en-US-x-sfg#female_1-local")) assertEquals(v, FEMININA, generoAndroid(v))
        for (v in listOf("pt-br-x-ptd-local", "en-us-x-iom-local", "en-us-x-tpd-network", "voz#male_1")) assertEquals(v, MASCULINA, generoAndroid(v))
        assertEquals(FEMININA, generoAndroid("qualquer", setOf("gender=female")))
        assertEquals(DESCONHECIDO, generoAndroid("pt-BR-language"))
    }

    @Test
    fun generoENomeDasVozesDaCasa() {
        assertEquals("Francisca", nomeDaCasa("pt-BR-FranciscaNeural", "pt-BR"))
        assertEquals(FEMININA, generoDaCasa("Francisca (calm)"))
        assertEquals(MASCULINA, generoDaCasa("Antonio"))
        assertEquals(DESCONHECIDO, generoDaCasa("Voz padrão"))
    }

    @Test
    fun nomesEOrigens() {
        assertEquals("Voz feminina 1", nomeDeVoz(FEMININA, 1))
        assertEquals("Voz 2", nomeDeVoz(DESCONHECIDO, 2))
        assertEquals("Microsoft, pela sua casa", origemDaCasa("tts.edge_tts"))
        assertEquals("Minha voz, pela sua casa", origemDaCasa("tts.minha_voz"))
    }
}
