package ai.bruninha.app.ui

import ai.bruninha.app.habilidades.RegrasScripts
import ai.bruninha.app.habilidades.Script
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun SecaoScripts() {
    val scripts = app().scripts
    val assistente = ajustes().nome
    val escopo = rememberCoroutineScope()
    var lista by remember { mutableStateOf(scripts.lista()) }
    var recado by remember { mutableStateOf("") }
    var rodando by remember { mutableStateOf<Job?>(null) }
    var apagando by remember { mutableStateOf<String?>(null) }
    // Editor: passos != null é editor aberto; antigo vazio é script novo.
    var passos by rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
    var nome by rememberSaveable { mutableStateOf("") }
    var antigo by rememberSaveable { mutableStateOf("") }

    fun editar(script: Script?) {
        antigo = script?.nome.orEmpty()
        nome = script?.nome.orEmpty()
        passos = ArrayList(script?.passos ?: listOf(""))
        recado = ""
    }

    Painel("Scripts temporários") {
        Nota("Uma lista de frases da casa, com esperas, guardada neste celular. Por voz, diga “criar script temporário”.")
        val aberto = passos
        if (aberto == null) {
            if (lista.isEmpty()) Nota("Você ainda não tem scripts.")
            lista.forEach { s ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s.nome)
                    Nota(s.passos.mapIndexed { i, p -> "${i + 1}. $p" }.joinToString("\n"))
                    RegrasScripts.motivoDaLista(s.passos, assistente)?.let { Recado(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Botao("Rodar", {
                            recado = "Rodando ${s.nome}. Fique nesta tela até terminar."
                            rodando = escopo.launch {
                                recado = scripts.rodar(s.nome, assistente)
                                rodando = null
                            }
                        }, Modifier.weight(1f), Tipo.PRINCIPAL, rodando == null)
                        Botao("Editar", { editar(s) }, Modifier.weight(1f), habilitado = rodando == null)
                        Botao("Apagar", { apagando = s.nome }, Modifier.weight(1f), habilitado = rodando == null)
                    }
                }
            }
            if (rodando != null) {
                Botao("Parar", {
                    rodando?.cancel()
                    rodando = null
                    recado = "Parei. Confira o que já tinha sido mandado para a casa."
                }, Modifier.fillMaxWidth(), Tipo.PERIGO)
            }
            Botao("Criar script", { editar(null) }, Modifier.fillMaxWidth(), habilitado = rodando == null)
        } else {
            fun mudar(como: (ArrayList<String>) -> Unit) {
                passos = ArrayList(aberto).also(como)
                recado = ""
            }
            Campo(nome, { nome = it }, "Nome do script")
            aberto.forEachIndexed { i, p ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Campo(p, { novo -> mudar { it[i] = novo } }, "Passo ${i + 1}", dica = "apagar a luz, ou esperar 5 segundos")
                    if (p.isNotBlank()) RegrasScripts.motivo(p, assistente)?.let { Recado(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Botao("Subir", { mudar { it.add(i - 1, it.removeAt(i)) } }, Modifier.weight(1f), habilitado = i > 0)
                        Botao("Descer", { mudar { it.add(i + 1, it.removeAt(i)) } }, Modifier.weight(1f), habilitado = i < aberto.lastIndex)
                        Botao("Tirar", { mudar { it.removeAt(i) } }, Modifier.weight(1f))
                    }
                }
            }
            Botao("Adicionar passo", { mudar { it.add("") } }, Modifier.fillMaxWidth(), habilitado = aberto.size < RegrasScripts.MAX_PASSOS)
            Botao("Salvar", {
                val erro = scripts.salvar(nome, aberto, assistente, antigo.ifEmpty { null })
                recado = erro.orEmpty()
                if (erro == null) {
                    passos = null
                    lista = scripts.lista()
                }
            }, Modifier.fillMaxWidth(), Tipo.PRINCIPAL)
            Botao("Cancelar", {
                passos = null
                recado = ""
            }, Modifier.fillMaxWidth())
        }
        Recado(recado)
    }

    apagando?.let { alvo ->
        Confirmar("Apagar o script?", "“$alvo” será apagado deste celular.", "Apagar", { apagando = null }, {
            recado = if (scripts.apagar(alvo)) "Apaguei $alvo." else "Não consegui apagar."
            lista = scripts.lista()
        })
    }
}
