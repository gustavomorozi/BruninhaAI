package ai.bruninha.app.ui

import ai.bruninha.app.base.Agente
import ai.bruninha.app.base.TesteCasa
import ai.bruninha.app.casa.Reservas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [reservas]: o valor guardado ("a,b"). Os agentes são lidos da casa; ninguém digita identificador. */
@Composable
fun SecaoReservas(reservas: String, aoMudar: (String) -> Unit) {
    val app = app()
    val escopo = rememberCoroutineScope()
    var agentes by remember { mutableStateOf<List<Agente>>(emptyList()) }
    var recado by remember { mutableStateOf("") }
    var buscando by remember { mutableStateOf(false) }
    val lista = Reservas.lista(reservas)
    fun nome(id: String) = agentes.firstOrNull { it.id == id }?.nome ?: id

    Painel("Assistentes reservas da casa") {
        Nota(
            "Se o assistente principal não entender um pedido, ela tenta estes, na ordem. " +
                "Quando não dá para saber se algo foi feito, ela não repete em outro.",
        )
        lista.forEachIndexed { i, id ->
            Text("${i + 1}. ${nome(id)}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Botao("Subir", { aoMudar(Reservas.guardar(lista.toMutableList().also { it.add(i - 1, it.removeAt(i)) })) },
                    Modifier.weight(1f), habilitado = i > 0)
                Botao("Tirar", { aoMudar(Reservas.guardar(lista - id)) }, Modifier.weight(1f))
            }
        }
        val livres = agentes.filter { it.id !in lista && it.id != "conversation.home_assistant" }
        if (livres.isNotEmpty() && lista.size < Reservas.MAXIMO) {
            Escolha("Adicionar reserva", livres.map { Opcao(it.id, it.nome) }, "", { aoMudar(Reservas.guardar(lista + it)) })
        }
        Botao("Buscar assistentes da casa", {
            buscando = true
            recado = ""
            escopo.launch {
                val acesso = withContext(Dispatchers.IO) { runCatching { app.assistente.acessoCasa() }.getOrNull() }
                when (val r = acesso?.let { app.casa.testar(it) }) {
                    is TesteCasa.Ok -> {
                        agentes = r.agentes
                        if (r.agentes.none { it.id != "conversation.home_assistant" }) recado = "A casa não tem outro assistente."
                    }
                    is TesteCasa.Falhou -> recado = r.motivo
                    null -> recado = "Conecte a casa primeiro."
                }
                buscando = false
            }
        }, Modifier.fillMaxWidth(), habilitado = !buscando)
        Recado(recado)
    }
}
