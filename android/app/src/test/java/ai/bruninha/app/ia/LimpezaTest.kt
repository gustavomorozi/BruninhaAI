package ai.bruninha.app.ia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LimpezaTest {
    @Test fun ocultaSegredos() {
        val casos = mapOf(
            "minha senha é abacaxi123" to "abacaxi123",
            "a senha e 998877" to "998877",
            "senha do wi-fi: casa azul 22" to "casa azul",
            "o código de verificação é 445566" to "445566",
            "token: valor-falso-123" to "valor-falso-123",
            "my password is hunter22" to "hunter22",
            "cartão 4111 1111 1111 1111" to "4111",
            "meu cpf é 111.444.777-35" to "444",
            "escreva para ana@example.com" to "ana@",
            "use " + "sk-" + "a".repeat(24) to "aaaaaaaa",
        )
        for ((texto, segredo) in casos) assertFalse(texto, segredo in ocultarSegredos(texto))
    }

    @Test fun naoMexeEmConversaComum() {
        for (t in listOf("qual é a senha do sucesso", "o pedido 1234 5678 9012 3456 chegou", "acenda a luz da sala às 19 horas")) {
            assertEquals(t, ocultarSegredos(t))
        }
    }

    @Test fun limpaRaciocinioFerramentasEMarcacao() {
        assertEquals("Oi!", limparResposta("<think>segredo\nplano</think>Oi!"))
        assertEquals("Oi!", limparResposta("raciocínio solto</think>\nassistant: Oi!"))
        assertEquals("Pronto.", limparResposta("Pronto.<tool_call>{\"a\":1}"))
        assertEquals("Feito.", limparResposta("""{"name":"abrir","arguments":{"x":"}"}} Feito."""))
        assertEquals("Título\num e dois\nsite", limparResposta("## Título\n- **um** e *dois*\n[site](https://example.com)"))
        assertEquals("Oi", limparResposta("system: \u200bO\u0007i\u202e"))
        assertEquals("2 * 3 * 4 e light.sala_de_estar", limparResposta("2 * 3 * 4 e light.sala_de_estar"))
    }

    @Test fun cortaEmFimDeFrase() {
        val r = limparResposta("Uma frase curta. ".repeat(300))
        assertTrue(r.length <= 2000)
        assertTrue(r.endsWith("curta."))
        assertTrue(limparResposta("a".repeat(5000)).length <= 2000)
    }
}
