package ai.bruninha.app.habilidades

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillsDaPessoaTest {
    private val nota = """
        ---
        name: cinema
        description: como a sala funciona
        ---
        # Cinema
        O projetor da sala leva um minuto para aquecer antes de mostrar o filme escolhido.
        A senha do aparelho é abacaxi.
        O servidor fica em 192.168.1.100 e responde em http://example.com/x
        abrir o portão antes do filme
    """.trimIndent()

    @Test fun leEFiltra() {
        val s = RegrasSkills.ler("pasta", listOf(nota))!!
        assertEquals("cinema", s.nome)
        assertFalse(s.trancada)
        val (texto, usadas) = RegrasSkills.consultar(RegrasSkills.trechos(listOf(s), setOf("cinema")), "quanto o projetor demora?")
        assertEquals(listOf("cinema"), usadas)
        listOf("abacaxi", "192.168", "example.com", "portão").forEach { assertFalse(it, it in texto) }
    }

    @Test fun desligadaOuTrancadaNaoEntra() {
        val s = RegrasSkills.ler("x", listOf(nota))!!
        assertTrue(RegrasSkills.trechos(listOf(s), emptySet()).isEmpty())
        val senha = Skill("minhas-senhas", "", listOf(nota))
        assertTrue(senha.trancada && RegrasSkills.trechos(listOf(senha), setOf(senha.nome)).isEmpty())
        assertEquals("", RegrasSkills.paraConversa(RegrasSkills.trechos(listOf(s), setOf("cinema")), "receita de bolo"))
    }

    @Test fun links() {
        assertEquals("https://api.github.com/repos/dono/repo/git/trees/HEAD?recursive=1", RegrasSkills.cru("https://github.com/dono/repo.git"))
        assertEquals("https://raw.githubusercontent.com/dono/repo/main/a/SKILL.md", RegrasSkills.cru("https://github.com/dono/repo/blob/main/a/SKILL.md"))
        assertNull(RegrasSkills.cru("http://example.com/a.md"))
    }
}
