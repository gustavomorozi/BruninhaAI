package ai.bruninha.app.voz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabelaVozesTest {
    @Test
    fun reconheceFemininasPeloNome() {
        assertTrue(vozFeminina("pt-br-x-afs-local"))
        assertTrue(vozFeminina("pt-br-x-afs-network"))
        assertTrue(vozFeminina("en-US-x-sfg#female_1-local"))
        assertTrue(vozFeminina("qualquer", setOf("gender=female")))
    }

    @Test
    fun naoChutaAsOutras() {
        assertFalse(vozFeminina("pt-br-x-ptd-local"))
        assertFalse(vozFeminina("en-us-x-iom-local"))
        assertFalse(vozFeminina("en-us-x-tpd-network"))
        assertFalse(vozFeminina("pt-BR-language"))
    }

    @Test
    fun nomesAmigaveis() {
        assertEquals("Voz feminina 1", nomeDeVoz(true, 1, false))
        assertEquals("Voz 2 (internet)", nomeDeVoz(false, 2, true))
        assertEquals("Voz 1 (internet, Motor)", nomeDeVoz(false, 1, true, "Motor"))
    }
}
