package ai.bruninha.app.dados

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class CofreCifradoTest {
    private class Memoria : Armazem {
        val dados = mutableMapOf<String, String>()
        var cheio = false
        override fun ler(nome: String) = dados[nome]
        override fun gravar(nome: String, valor: String) {
            if (cheio) throw IOException("disco")
            dados[nome] = valor
        }
        override fun apagar(nome: String) { dados.remove(nome) }
        override fun limpar() = dados.clear()
    }

    private fun nova(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private var chave = nova()
    private val memoria = Memoria()
    private val cofre = CofreCifrado({ chave }, memoria, { chave = nova() })
    private val destino = "https://example.com:443"

    @Test fun idaEVoltaSemGravarOValor() {
        cofre.guardar("casa", destino, "chave-falsa")
        assertEquals("chave-falsa", cofre.ler("casa", destino))
        assertFalse(memoria.dados.values.any { "chave-falsa" in it || "example.com" in it })
    }

    @Test fun cadaGravacaoTemOutroIv() {
        cofre.guardar("casa", destino, "chave-falsa")
        val antes = memoria.dados.getValue("casa").split('|')[2]
        cofre.guardar("casa", destino, "chave-falsa")
        assertNotEquals(antes, memoria.dados.getValue("casa").split('|')[2])
    }

    @Test fun outroDestinoNaoLe() {
        cofre.guardar("casa", destino, "chave-falsa")
        assertNull(cofre.ler("casa", "http://10.0.0.5:8123"))
    }

    @Test fun adulteradoOuLixoNaoLe() {
        cofre.guardar("casa", destino, "chave-falsa")
        val partes = memoria.dados.getValue("casa").split('|').toMutableList()
        partes[3] = (if (partes[3][0] == 'A') "B" else "A") + partes[3].drop(1)
        memoria.dados["casa"] = partes.joinToString("|")
        assertNull(cofre.ler("casa", destino))
        memoria.dados["casa"] = "lixo"
        assertNull(cofre.ler("casa", destino))
    }

    @Test fun entradaTrocadaDeNomeNaoLe() {
        cofre.guardar("casa", destino, "chave-falsa")
        cofre.guardar("ia.openai", destino, "outra-falsa")
        val casa = memoria.dados.getValue("casa")
        memoria.dados["casa"] = memoria.dados.getValue("ia.openai")
        memoria.dados["ia.openai"] = casa
        assertNull(cofre.ler("casa", destino))
        assertNull(cofre.ler("ia.openai", destino))
    }

    @Test fun apaga() {
        cofre.guardar("a", destino, "chave-falsa")
        cofre.guardar("b", destino, "chave-falsa")
        cofre.apagar("a")
        assertNull(cofre.ler("a", destino))
        cofre.apagarTudo()
        assertNull(cofre.ler("b", destino))
    }

    @Test fun chavePerdidaNaoLeEGuardarRecria() {
        var valida = false
        var atual = nova()
        val c = CofreCifrado({ check(valida); atual }, memoria, { valida = true; atual = nova() })
        assertNull(c.ler("casa", destino))
        c.guardar("casa", destino, "chave-falsa")
        assertEquals("chave-falsa", c.ler("casa", destino))
        atual = nova()
        assertNull(c.ler("casa", destino))
    }

    @Test fun erroDeDiscoAvisaSemOValor() {
        memoria.cheio = true
        val erro = assertThrows(IOException::class.java) { cofre.guardar("casa", destino, "chave-falsa") }
        assertFalse(erro.message.orEmpty().contains("chave-falsa"))
    }
}
