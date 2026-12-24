package ai.bruninha.app.ia

import ai.bruninha.app.rede.Endereco
import ai.bruninha.app.rede.Enderecos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvedoresTest {
    @Test fun todosOsProntosSaoHttpsETemModelo() {
        assertEquals(Provedores.lista.size, Provedores.lista.map { it.id }.distinct().size)
        for (p in Provedores.lista.filter { it.id != "personalizado" }) {
            val e = Enderecos.conferir(p.endereco("http://10.0.0.5")) as Endereco.Valido
            assertEquals(p.base, e.url)
            assertTrue(p.id, p.exigeChave && p.modeloSugerido.isNotBlank() && p.siteDaChave.startsWith("https://"))
        }
    }

    @Test fun personalizadoUsaOEnderecoDaPessoa() {
        val p = Provedores.de("personalizado")!!
        assertEquals("http://10.0.0.5:11434/v1", p.endereco(" http://10.0.0.5:11434/v1/ "))
        assertTrue(!p.exigeChave)
        assertNull(Provedores.de(""))
    }
}
