package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import kotlinx.coroutines.runBlocking

internal class AgendaFalsa(var resposta: Agendado = Agendado.NO_HORARIO) : GuardaLembretes, AgendaDeAvisos {
    val lista = mutableListOf<Lembrete>()
    private var proximo = 1

    override fun todos() = lista.toList()
    override fun salvar(lembrete: Lembrete): Lembrete {
        val salvo = if (lembrete.id == 0) lembrete.copy(id = proximo++) else lembrete
        lista.removeAll { it.id == salvo.id }
        lista.add(salvo)
        return salvo
    }
    override fun apagar(id: Int) = lista.removeAll { it.id == id }
    override fun agendar(lembrete: Lembrete) = resposta
    override fun cancelar(id: Int) = Unit
}

internal class MemoriaFalsa : GuardaMemoria {
    var fatos = emptyList<String>()
    override fun ler() = fatos
    override fun salvar(fatos: List<String>): Boolean {
        this.fatos = fatos
        return true
    }
}

internal fun Habilidade.dizer(texto: String, continua: Boolean = false, conversa: Int = 1, bloqueado: Boolean = false): RespostaLocal? =
    runBlocking { tentar(PedidoLocal(texto, "Bruninha", "pt-BR", true, conversa, bloqueado), continua) }
