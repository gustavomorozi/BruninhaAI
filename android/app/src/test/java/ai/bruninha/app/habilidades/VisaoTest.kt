package ai.bruninha.app.habilidades

import ai.bruninha.app.base.RespostaLocal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VisaoTest {
    private class CameraFalsa : CameraDoModo {
        var fotos = 0
        var acesa = false
        override suspend fun foto(): ByteArray {
            fotos++
            return byteArrayOf(1)
        }
        override suspend fun trocar() = true
        override suspend fun lanterna(ligar: Boolean): Boolean {
            acesa = ligar
            return true
        }
    }

    private val modo = ModoVisao()
    private val camera = CameraFalsa()
    private var permitida = true
    private val visao = Visao(modo, { permitida }, { true }, { _, pergunta -> "vi: $pergunta" }, esperaCameraMs = 10)

    private fun aberta() {
        modo.ligado.value = true
        modo.camera.value = camera
    }

    @Test fun liga() {
        for (f in listOf("modo visão", "Bruninha, liga a câmera", "ativa o modo visão", "pode ligar a câmera por favor")) {
            modo.ligado.value = false
            modo.camera.value = camera
            assertNotNull(f, visao.dizer(f))
            assertTrue(f, modo.ligado.value)
        }
    }

    @Test fun desliga() {
        for (f in listOf("desliga a câmera", "sai do modo visão", "sair do modo visão", "fecha o modo visão")) {
            aberta()
            assertEquals(f, "Saí do Modo Visão.", visao.dizer(f)?.fala)
            assertEquals(false, modo.ligado.value)
        }
    }

    @Test fun naoRoubaACasa() {
        assertNull(visao.dizer("desliga a câmera")) // desligada: pode ser a da casa
        assertNull(visao.dizer("liga a câmera da sala"))
        assertNull(visao.dizer("liga a lanterna"))
        aberta()
        for (f in listOf("acende a luz da sala", "liga a tv", "qual a temperatura da sala", "abre a cortina", "desliga a câmera da garagem")) {
            assertNull(f, visao.dizer(f))
            assertNull(f, visao.resto.dizer(f))
        }
        assertEquals(0, camera.fotos)
    }

    @Test fun perguntasLevamFoto() {
        aberta()
        for (f in listOf("o que é isso?", "o que você está vendo", "lê o que está escrito aqui", "quantas calorias tem nisso")) {
            assertEquals(f, "vi: $f", visao.dizer(f)?.fala)
        }
        assertEquals(4, camera.fotos)
        assertNull(visao.dizer("qual a previsão para esse fim de semana"))
        assertNotNull(visao.resto.dizer("qual a marca"))
        assertNull(visao.resto.dizer("obrigado"))
        assertNull(visao.dizer("me lembra disso amanhã"))
        assertEquals(5, camera.fotos)
    }

    @Test fun desligadaOfereceLigar() {
        val r = visao.dizer("o que é isso que estou te mostrando?")
        assertTrue(r!!.espera)
        assertEquals(false, modo.ligado.value)
        modo.camera.value = camera
        assertNotNull(visao.dizer("sim", continua = true))
        assertTrue(modo.ligado.value)
        assertEquals(0, camera.fotos)
    }

    @Test fun semPermissaoNaoLiga() {
        permitida = false
        assertTrue("ajustes" in visao.dizer("modo visão")!!.fala)
        assertEquals(false, modo.ligado.value)
        aberta()
        assertTrue("ajustes" in visao.dizer("o que é isso")!!.fala)
        assertEquals(0, camera.fotos)
    }

    @Test fun bloqueado() {
        assertEquals(RespostaLocal.DESBLOQUEIE, visao.dizer("liga a câmera", bloqueado = true))
        aberta()
        assertEquals(RespostaLocal.DESBLOQUEIE, visao.dizer("o que é isso", bloqueado = true))
        assertEquals(0, camera.fotos)
    }

    @Test fun lanternaETrocaSoComACamera() {
        aberta()
        assertEquals("Lanterna ligada.", visao.dizer("liga a lanterna")?.fala)
        assertTrue(camera.acesa)
        assertEquals("Troquei a câmera.", visao.dizer("troca de câmera")?.fala)
    }
}
