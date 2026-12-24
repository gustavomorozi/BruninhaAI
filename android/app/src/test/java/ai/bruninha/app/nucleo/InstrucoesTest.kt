package ai.bruninha.app.nucleo

import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class InstrucoesTest {
    @Test fun sabeADataEAHora() {
        val texto = Instrucoes.montar("Ana", "pt-BR", LocalDateTime.of(2026, 12, 24, 1, 35))
        assertTrue(texto, "agora é quinta-feira, 24 de dezembro de 2026, 01:35" in texto)
    }
}
