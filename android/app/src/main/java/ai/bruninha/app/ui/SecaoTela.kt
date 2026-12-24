package ai.bruninha.app.ui

import ai.bruninha.app.dados.AjustesTela
import ai.bruninha.app.dados.GuardaConversa
import ai.bruninha.app.dados.GuardaTela
import ai.bruninha.app.dados.LugarRede
import ai.bruninha.app.dados.TamanhoRede
import ai.bruninha.app.dados.Transferir
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.sistema.PapelDeParede
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Coloque na tela da conversa: enquanto ela ouve, pensa ou fala, o visor não apaga. */
@Composable
fun TelaAcesa(fase: Fase) {
    val vista = LocalView.current
    val tela = GuardaTela.de(LocalContext.current)
    val o by tela.ajustes.collectAsStateWithLifecycle()
    val acesa = o.telaAcesa && fase != Fase.ESPERA
    DisposableEffect(vista, acesa) {
        vista.keepScreenOn = acesa
        onDispose { vista.keepScreenOn = false }
    }
}

/** Histórico, rede flutuante, papel de parede e levar os ajustes para outro celular. */
@Composable
fun SecaoTela() {
    val contexto = LocalContext.current.applicationContext
    val tela = remember { GuardaTela.de(contexto) }
    val historico = remember { GuardaConversa.de(contexto) }
    val o by tela.ajustes.collectAsStateWithLifecycle()
    fun mudar(como: (AjustesTela) -> AjustesTela) {
        tela.mudar(como)
        historico.conferir()
    }

    Historico(o, ::mudar, historico)

    Painel("Rede flutuante") {
        Nota("A rede que aparece por cima de outros aplicativos. Vale na próxima vez que ela aparecer.")
        Escolha("Posição", LugarRede.entries.map { Opcao(it.name, it.nome) }, o.lugar.name, { id ->
            mudar { it.copy(lugar = LugarRede.valueOf(id)) }
        })
        Escolha("Tamanho", TamanhoRede.entries.map { Opcao(it.name, it.nome) }, o.tamanho.name, { id ->
            mudar { it.copy(tamanho = TamanhoRede.valueOf(id)) }
        })
        Interruptor("Tela acesa enquanto conversa", o.telaAcesa, { v -> mudar { it.copy(telaAcesa = v) } }, "O visor não apaga enquanto ela ouve, pensa ou fala.")
        Interruptor("Modo leve", o.leve, { v -> mudar { it.copy(leve = v) } }, "A rede com menos traços e mais devagar em espera, para gastar menos bateria.")
    }

    Papel()
    LevarAjustes(tela)
}

@Composable
private fun Historico(o: AjustesTela, mudar: ((AjustesTela) -> AjustesTela) -> Unit, historico: GuardaConversa) {
    val assistente = app().assistente
    var apagar by remember { mutableStateOf(false) }
    var recado by remember { mutableStateOf("") }
    Painel("Histórico da conversa") {
        Interruptor(
            "Guardar a conversa neste celular", o.historico, { v -> mudar { it.copy(historico = v) } },
            "Fica só no aplicativo, sem cópia de segurança. Desligar apaga o que já foi guardado.",
        )
        if (o.historico) {
            Escolha("Quantas mensagens", AjustesTela.MAXIMOS.map { Opcao("$it", "Até $it mensagens") }, "${o.maximo}", { id ->
                mudar { it.copy(maximo = id.toInt()) }
            })
            Escolha("Por quanto tempo", AjustesTela.DIAS.map { Opcao("$it", if (it == 1) "1 dia" else "$it dias") }, "${o.dias}", { id ->
                mudar { it.copy(dias = id.toInt()) }
            })
        }
        Botao("Apagar tudo", { apagar = true }, Modifier.fillMaxWidth())
        Recado(recado)
    }
    if (apagar) {
        Confirmar("Apagar a conversa?", "Some da tela e do que está guardado. Não dá para desfazer.", "Apagar", { apagar = false }, {
            assistente.limpar()
            historico.apagar()
            recado = "Conversa apagada."
        })
    }
}

@Composable
private fun Papel() {
    val contexto = LocalContext.current
    var recado by remember { mutableStateOf("") }
    Painel("Papel de parede") {
        Nota("A rede na cor escolhida, se mexendo no fundo do celular. Para quando não está à vista e fica parada na economia de bateria.")
        Botao("Usar como papel de parede", {
            recado = if (contexto.abrir(PapelDeParede.escolher(contexto))) "" else "Este celular não aceita papel de parede animado."
        }, Modifier.fillMaxWidth())
        Recado(recado)
    }
}

@Composable
private fun LevarAjustes(tela: GuardaTela) {
    val app = app()
    val contexto = LocalContext.current.applicationContext
    val escopo = rememberCoroutineScope()
    var recado by remember { mutableStateOf("") }
    var proposta by remember { mutableStateOf<Transferir.Importacao?>(null) }

    val salvar = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { onde ->
        if (onde != null) {
            escopo.launch {
                val texto = Transferir.exportar(app.guarda.ajustes.value, app.scripts.lista(), tela.ajustes.value)
                val deu = withContext(Dispatchers.IO) { escrever(contexto, onde, texto) }
                recado = if (deu) "Arquivo salvo. Ele não leva nenhuma chave." else "Não consegui salvar o arquivo."
            }
        }
    }
    val abrir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { qual ->
        if (qual != null) {
            escopo.launch {
                val texto = withContext(Dispatchers.IO) { lerArquivo(contexto, qual) }
                val p = texto?.let {
                    Transferir.importar(it, app.guarda.ajustes.value, app.scripts.lista(), tela.ajustes.value)
                }
                when {
                    p == null -> recado = "Esse arquivo não é de ajustes deste aplicativo."
                    p.mudancas.isEmpty() -> recado = (listOf("Nada para mudar.") + p.recusados).joinToString("\n")
                    else -> {
                        recado = ""
                        proposta = p
                    }
                }
            }
        }
    }

    Painel("Levar os ajustes") {
        Nota("Salva os ajustes e os scripts num arquivo. Chaves e senhas não vão: no outro celular, cole as chaves de novo.")
        Botao("Salvar em arquivo", { salvar.launch("ajustes-do-assistente.json") }, Modifier.fillMaxWidth())
        Botao("Trazer de um arquivo", { abrir.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, Modifier.fillMaxWidth())
        proposta?.let { p ->
            Rotulo("O que vai mudar")
            p.mudancas.forEach { Nota("• $it", cor = LocalPaleta.current.texto) }
            Recado(p.recusados.joinToString("\n"))
            Botao("Aplicar", {
                proposta = null
                app.guarda.mudar { p.ajustes }
                tela.mudar { p.tela }
                GuardaConversa.de(contexto).conferir()
                val falhas = p.scripts.count { app.scripts.salvar(it.nome, it.passos, p.ajustes.nome, antigo = it.nome) != null }
                recado = if (falhas == 0) "Ajustes trazidos." else "Ajustes trazidos, mas $falhas script(s) não foram guardados."
            }, Modifier.fillMaxWidth(), Tipo.PRINCIPAL)
            Botao("Cancelar", { proposta = null }, Modifier.fillMaxWidth())
        }
        Recado(recado)
    }
}

private fun escrever(c: Context, onde: Uri, texto: String): Boolean = runCatching {
    // "wt": sem sobrar o fim de um arquivo maior que já existia.
    c.contentResolver.openOutputStream(onde, "wt")!!.use { it.write(texto.toByteArray()) }
}.isSuccess

/** null = não deu para ler, ou grande demais para ser de ajustes. */
private fun lerArquivo(c: Context, qual: Uri): String? = runCatching {
    c.contentResolver.openInputStream(qual)!!.use { entrada ->
        val bytes = java.io.ByteArrayOutputStream()
        val pedaco = ByteArray(8192)
        while (bytes.size() <= Transferir.MAXIMO_BYTES) {
            val n = entrada.read(pedaco)
            if (n < 0) break
            bytes.write(pedaco, 0, n)
        }
        if (bytes.size() > Transferir.MAXIMO_BYTES) null else bytes.toString("UTF-8")
    }
}.getOrNull()
