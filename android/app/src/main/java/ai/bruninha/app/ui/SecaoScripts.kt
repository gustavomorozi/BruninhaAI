package ai.bruninha.app.ui

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.casa.Envio
import ai.bruninha.app.casa.Planejado
import ai.bruninha.app.casa.Plano
import ai.bruninha.app.casa.ScriptNaCasa
import ai.bruninha.app.habilidades.RegrasScripts
import ai.bruninha.app.habilidades.Script
import ai.bruninha.app.seguranca.FiltroTrancas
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SecaoScripts() {
    val app = app()
    val scripts = app.scripts
    val a = ajustes()
    val assistente = a.nome
    val escopo = rememberCoroutineScope()
    var lista by remember { mutableStateOf(scripts.lista()) }
    var recado by remember { mutableStateOf("") }
    var rodando by remember { mutableStateOf<Job?>(null) }
    var apagando by remember { mutableStateOf<String?>(null) }
    var enviando by remember { mutableStateOf<Plano?>(null) }
    var retirando by remember { mutableStateOf<String?>(null) }
    var ocupado by remember { mutableStateOf(false) }

    fun naCasa(fazer: suspend (Acesso) -> Envio) {
        ocupado = true
        recado = "Falando com o Home Assistant…"
        escopo.launch {
            try {
                val acesso = withContext(Dispatchers.IO) { app.assistente.acessoCasa() }
                recado = if (acesso == null) "O Home Assistant não está configurado." else fazer(acesso).fala
            } finally {
                ocupado = false
            }
        }
    }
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
                    if (a.haEndereco.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Botao("Enviar pro HA", {
                            when (val p = ScriptNaCasa.planejar(s, assistente, a.idioma, a.haAgente, FiltroTrancas())) {
                                is Planejado.Recusado -> recado = p.motivo
                                is Planejado.Pronto -> enviando = p.plano
                            }
                        }, Modifier.weight(1f), habilitado = !ocupado)
                        Botao("Tirar do HA", { retirando = s.nome }, Modifier.weight(1f), habilitado = !ocupado)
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

    enviando?.let { plano ->
        Confirmar(
            "Criar no Home Assistant?",
            "Será criado o script “${plano.nome}”, com estes passos:\n" + plano.passos.mapIndexed { i, x -> "${i + 1}. $x" }.joinToString("\n"),
            "Criar", { enviando = null }, { naCasa { app.envio.enviar(it, plano) } },
        )
    }
    retirando?.let { alvo ->
        Confirmar(
            "Tirar do Home Assistant?", "“$alvo” sai da casa e continua neste celular. Só tiro o que foi enviado daqui.",
            "Tirar", { retirando = null }, { naCasa { app.envio.retirar(it, alvo) } },
        )
    }
    apagando?.let { alvo ->
        Confirmar("Apagar o script?", "“$alvo” será apagado deste celular.", "Apagar", { apagando = null }, {
            recado = if (scripts.apagar(alvo)) "Apaguei $alvo." else "Não consegui apagar."
            lista = scripts.lista()
        })
    }
}
