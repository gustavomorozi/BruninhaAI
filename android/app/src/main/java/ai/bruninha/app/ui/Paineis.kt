package ai.bruninha.app.ui

import ai.bruninha.app.BuildConfig
import ai.bruninha.app.base.VOZ_DA_CASA
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.nucleo.Caminho
import ai.bruninha.app.nucleo.Fase
import ai.bruninha.app.nucleo.Mensagem
import ai.bruninha.app.nucleo.Resultado
import ai.bruninha.app.nucleo.Trajeto
import ai.bruninha.app.nucleo.ultimasAcoes
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

/** Os painéis do programa do PC (Caminho, Agora e Sistema) numa tela só. [aoLimpar]: apaga a conversa. */
@Composable
fun TelaPaineis(caminho: Caminho, aoLimpar: () -> Unit, aoVoltar: () -> Unit) {
    val estado by app().assistente.estado.collectAsStateWithLifecycle()
    val trajeto by caminho.estado.collectAsStateWithLifecycle()
    val a = ajustes()
    val p = LocalPaleta.current
    androidx.activity.compose.BackHandler(onBack = aoVoltar)
    Box(Modifier.fillMaxSize().fundo(p).windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                BotaoIcone(Icones.Voltar, "Voltar", aoVoltar)
                Text("Painéis", Modifier.semantics { heading() }, style = Letra.titulo, color = p.acento)
            }
            PainelAgora(estado.fase, estado.mensagens, a.nome, aoLimpar)
            PainelCaminho(trajeto, estado.fase, caminho.agora())
            PainelSistema()
        }
    }
}

/** De cima para baixo: voz, quem tentou, quem resolveu, fala. Some depois de um silêncio, como no PC. */
@Composable
fun PainelCaminho(trajeto: Trajeto, fase: Fase, agora: Long, modifier: Modifier = Modifier) {
    var limpo by remember { mutableStateOf(false) }
    val ativo = trajeto.andando || fase == Fase.PENSANDO || fase == Fase.FALANDO
    LaunchedEffect(trajeto.id, ativo) {
        limpo = false
        if (!ativo) {
            delay((Caminho.SILENCIO_MS - (agora - trajeto.terminou)).coerceIn(0, Caminho.SILENCIO_MS))
            limpo = true
        }
    }
    Painel("Caminho", modifier) {
        if (trajeto.etapas.isEmpty() || (limpo && !ativo)) {
            Nota("Esperando você chamar. O caminho aparece aqui.")
            return@Painel
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            trajeto.etapas.forEach { e ->
                val fim = listOf(
                    when (e.resultado) {
                        Resultado.AGORA -> "trabalhando…"
                        Resultado.PASSOU -> "passou adiante"
                        Resultado.ERRO -> "falhou"
                        Resultado.OK -> ""
                    },
                    if (e.ms > 0) Caminho.tempo(e.ms) else "",
                ).filter { it.isNotEmpty() }.joinToString(" · ")
                No(e.tipo.nome, e.nome, e.resultado, fim)
            }
        }
    }
}

@Composable
private fun No(tipo: String, nome: String, resultado: Resultado, fim: String) {
    val p = LocalPaleta.current
    val cor = if (resultado == Resultado.ERRO) p.alerta else p.acento
    Row(
        Modifier.fillMaxWidth().alpha(if (resultado == Resultado.PASSOU) 0.55f else 1f).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val cheio = when (resultado) {
            Resultado.AGORA -> p.cor
            Resultado.OK -> p.cor.copy(alpha = 0.25f)
            else -> p.cor.copy(alpha = 0f)
        }
        Box(
            Modifier.size(16.dp).then(if (resultado == Resultado.AGORA) Modifier.brilho(p.acento, 8.dp, 10.dp) else Modifier)
                .clip(CircleShape).background(cheio).border(1.5.dp, cor, CircleShape),
        )
        Column(Modifier.weight(1f)) {
            Nota(tipo)
            Text(nome, style = Letra.pequena, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Nota(fim, cor = if (resultado == Resultado.ERRO) p.alerta else p.fraco)
    }
}

/** O que ela está fazendo e os últimos pedidos com as respostas. */
@Composable
fun PainelAgora(fase: Fase, mensagens: List<Mensagem>, nome: String, aoLimpar: () -> Unit, modifier: Modifier = Modifier) {
    var confirmar by remember { mutableStateOf(false) }
    Painel("Agora", modifier) {
        TextoEstado(fase)
        val acoes = ultimasAcoes(mensagens)
        if (acoes.isEmpty()) Nota("Nada ainda. Peça algo para eu fazer.")
        acoes.forEach { a ->
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (a.pedido.isNotEmpty()) {
                    Rotulo("Você", cor = LocalPaleta.current.fraco)
                    Text(a.pedido, style = Letra.pequena, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                if (a.origem != null) {
                    Rotulo("$nome · ${a.origem.name}")
                    Text(a.resposta, style = Letra.pequena, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (mensagens.isNotEmpty()) Botao("Limpar", { confirmar = true }, Modifier.fillMaxWidth())
    }
    if (confirmar) {
        Confirmar("Limpar a conversa?", "As mensagens somem da tela e eu esqueço o assunto.", "Limpar", { confirmar = false }, aoLimpar)
    }
}

private class DadosDoAparelho(val bateria: String, val internet: String)

private fun ler(c: Context): DadosDoAparelho {
    val estado = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val nivel = estado?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val escala = estado?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val carregando = (estado?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    val bateria = if (nivel < 0 || escala <= 0) "não informada" else "${nivel * 100 / escala}%" + if (carregando) ", na tomada" else ""
    val redes = c.getSystemService(ConnectivityManager::class.java)
    val r = redes.getNetworkCapabilities(redes.activeNetwork)
    val internet = when {
        r == null || !r.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) -> "sem internet"
        r.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "pelo Wi-Fi"
        r.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "pelos dados do celular"
        else -> "conectada"
    }
    return DadosDoAparelho(bateria, internet)
}

@Composable
fun PainelSistema(modifier: Modifier = Modifier) {
    val contexto = LocalContext.current.applicationContext
    val a = ajustes()
    val l = ligacoes()
    val voz = app().voz
    val aparelho by produceState(DadosDoAparelho("…", "…"), contexto) {
        while (true) {
            value = ler(contexto)
            delay(5_000)
        }
    }
    val emUso by produceState("Automática", a.voz, a.idioma) {
        value = when {
            a.voz.isEmpty() -> "Automática, do celular"
            a.voz.startsWith(VOZ_DA_CASA) -> "Da casa" + a.voz.substringAfterLast('|').let { if (it.isEmpty()) "" else " · $it" }
            else -> runCatching { voz.vozes(a.idioma).firstOrNull { it.id == a.voz }?.nome }.getOrNull() ?: "Escolhida nos ajustes"
        }
    }
    Painel("Sistema", modifier) {
        Linha("App", "Versão ${BuildConfig.VERSION_NAME}")
        Linha("Cérebro", Provedores.de(a.provedor)?.let { "${a.modelo.ifEmpty { "sem modelo" }} · ${it.nome}" } ?: "Sem conversa por IA")
        Linha("Casa", when {
            l == null -> "…"
            l.faltaCasa == null -> "Configurada"
            else -> l.faltaCasa.replaceFirstChar { it.uppercase() }
        })
        if (a.haEndereco.isNotEmpty()) Linha("Agente da casa", a.haAgente.ifEmpty { "O preferido da casa" })
        Linha("Voz para texto", when {
            a.ouvirPelaCasa -> "Pela casa (Home Assistant)"
            a.ouvirSemInternet -> "Do Android, sem internet"
            else -> "Do Android"
        })
        if (a.porNome) Linha("Detector do nome", "Neste celular")
        Linha("Texto para voz", if (a.falarRespostas) emUso else "Desligada")
        Linha("Bateria", aparelho.bateria)
        Linha("Internet", aparelho.internet.replaceFirstChar { it.uppercase() })
    }
}

@Composable
private fun Linha(rotulo: String, valor: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Rotulo(rotulo, cor = LocalPaleta.current.fraco)
        Text(valor, Modifier.weight(1f), style = Letra.pequena, textAlign = TextAlign.End)
    }
}
