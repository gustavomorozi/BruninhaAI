package ai.bruninha.app.ia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PrivacidadeTest {
    @Test fun destinos() {
        assertEquals(Destino.LOCAL, Privacidade.destino("personalizado", "llama", true))
        assertEquals(Destino.GRATIS, Privacidade.destino("personalizado", "x:cloud", true))
        assertEquals(Destino.GRATIS, Privacidade.destino("openrouter", "a/b:free", false))
        assertEquals(Destino.ASSINATURA, Privacidade.destino("openrouter", "a/b", false))
        assertEquals(Destino.ASSINATURA, Privacidade.destino("claude", "m", false))
        assertEquals(Destino.GRATIS, Privacidade.destino("gemini", "m", false))
    }

    @Test fun privadoSoSaiLiberado() {
        assertEquals(Privacidade.RETIDO, Privacidade.privado("agenda", Destino.GRATIS, false))
        assertEquals("agenda", Privacidade.privado("agenda", Destino.GRATIS, true))
        assertEquals("agenda", Privacidade.privado("agenda", Destino.ASSINATURA, false))
    }

    @Test fun tiraOQueAsOutrasRegrasNaoPegam() {
        assertFalse("abacaxi" in Privacidade.semSegredos("Conteúdo da chave : abacaxi 22"))
        assertFalse("minha-chave-falsa" in Privacidade.semSegredos("veja minha-\u200Bchave-falsa", listOf("minha-chave-falsa")))
        val b64 = java.util.Base64.getEncoder().withoutPadding().encodeToString("minha-chave-falsa".encodeToByteArray())
        assertFalse(b64 in Privacidade.semSegredos("x $b64", listOf("minha-chave-falsa")))
    }
}
