package ai.bruninha.app.habilidades

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

internal fun casos(): JSONObject {
    var pasta: File? = File(System.getProperty("user.dir")!!).absoluteFile
    while (pasta != null) {
        val f = File(pasta, "src/test/resources/casos/lembretes_casos.json")
        if (f.isFile) return JSONObject(f.readText())
        pasta = pasta.parentFile
    }
    error("sem lembretes_casos.json")
}

class QuandoFaladoTest {
    private val json = casos()
    private val agora = LocalDateTime.parse(json.getString("agora"))

    @Test
    fun casosComuns() {
        val lista = json.getJSONArray("quando")
        for (i in 0 until lista.length()) {
            val c = lista.getJSONObject(i)
            val frase = c.getString("frase")
            val quer = if (c.isNull("quando")) null else LocalDateTime.parse(c.getString("quando"))
            assertEquals(frase, quer, QuandoFalado.quando(frase, agora))
        }
    }

    @Test
    fun respostaAceitaNumeroSolto() {
        assertNull(QuandoFalado.quando("6", agora))
        assertEquals(agora.withHour(18), QuandoFalado.quando("6", agora, Modo.RESPOSTA))
        assertEquals(agora.plusMinutes(10), QuandoFalado.quando("10 minutos", agora, Modo.RESPOSTA))
        assertEquals(agora.plusDays(1).withHour(9), QuandoFalado.quando("amanhã 9", agora, Modo.RESPOSTA))
    }
}
