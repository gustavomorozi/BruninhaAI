package ai.bruninha.app.dados

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.Pronuncia
import org.junit.Assert.assertEquals
import org.junit.Test

class AjustesJsonTest {
    @Test fun idaEVoltaDeTodosOsCampos() {
        val a = Ajustes(
            primeiroUsoFeito = true, nome = "Ana 2", cor = "#A0b1C2", idioma = "en-US", voz = "voz-1",
            velocidade = 1.3f, falarRespostas = false, ouvirSemInternet = true, provedor = "personalizado",
            modelo = "modelo-1", enderecoIa = "http://10.0.0.5:11434/v1", haEndereco = "http://homeassistant.local:8123",
            haAgente = "conversation.teste", ouvirPelaCasa = true, avisarCasa = true, bolha = true,
            personalidade = "direta", cidade = "Recife", seguirS = 0, reserva = "openai", reservaModelo = "m2",
            porNome = true, apelidos = "ana, aninha", sensibilidade = 5, casaBloqueada = false, soDono = true, redeFlutuante = false, transparencia = 35, fundoChamada = 40, pontoEscuta = true, confirmaRapida = false, fecharRapido = false,
            pronuncias = listOf(Pronuncia("Edith", "Edíti"), Pronuncia("kWh", "quilowatt-hora", false)),
        )
        assertEquals(a, ajustesDeJson(a.paraJson()))
    }

    @Test fun pronunciaEstragadaSaiESoElaSai() {
        val a = ajustesDeJson("""{"nome":"Ana","pronuncias":[1,{},{"escrita":"a"},{"escrita":" ","fala":"x"},{"escrita":"Edith","fala":"Edíti"}]}""")
        assertEquals(Ajustes(nome = "Ana", pronuncias = listOf(Pronuncia("Edith", "Edíti"))), a)
        assertEquals(emptyList<Pronuncia>(), ajustesDeJson("""{"pronuncias":[]}""").pronuncias)
        assertEquals(Ajustes(), ajustesDeJson("""{"pronuncias":"x"}"""))
    }

    @Test fun lixoViraPadrao() {
        for (t in listOf(null, "", "nada", "[]", "{}")) assertEquals(Ajustes(), ajustesDeJson(t))
    }

    @Test fun campoInvalidoViraPadraoEOResto() {
        val a = ajustesDeJson(
            """{"nome":"<b>","cor":"azul","velocidade":9,"idioma":"fr-FR","bolha":"sim","voz":null,"modelo":"m"}""",
        )
        assertEquals(Ajustes(modelo = "m"), a)
        assertEquals("Bruninha", ajustesDeJson("""{"nome":"A"}""").nome)
        assertEquals("Bruninha", ajustesDeJson("""{"nome":"${"a".repeat(25)}"}""").nome)
        assertEquals(1f, ajustesDeJson("""{"velocidade":0.4}""").velocidade, 0f)
    }
}
