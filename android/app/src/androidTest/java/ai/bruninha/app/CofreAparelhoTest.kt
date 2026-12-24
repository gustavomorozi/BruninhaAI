package ai.bruninha.app

import ai.bruninha.app.dados.CofreAndroid
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Keystore de verdade. Usa um nome só do teste, para não apagar o que já estiver salvo. */
@RunWith(AndroidJUnit4::class)
class CofreAparelhoTest {
    private val contexto = InstrumentationRegistry.getInstrumentation().targetContext
    private val cofre = CofreAndroid(contexto)
    private val nome = "teste.cofre"
    private val destino = "https://example.com:443"

    @After fun limpar() = cofre.apagar(nome)

    @Test fun idaEVoltaSemTextoClaroNoDisco() {
        cofre.guardar(nome, destino, "chave-falsa")
        assertEquals("chave-falsa", cofre.ler(nome, destino))
        val xml = File(contexto.applicationInfo.dataDir, "shared_prefs/cofre.xml").readText()
        assertFalse("chave-falsa" in xml)
    }

    @Test fun destinoTrocadoNaoLe() {
        cofre.guardar(nome, destino, "chave-falsa")
        assertNull(cofre.ler(nome, "http://10.0.0.5:8123"))
    }

    @Test fun sobreviveANovaInstancia() {
        cofre.guardar(nome, destino, "chave-falsa")
        assertEquals("chave-falsa", CofreAndroid(contexto).ler(nome, destino))
    }
}
