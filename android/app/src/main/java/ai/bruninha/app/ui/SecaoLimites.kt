package ai.bruninha.app.ui

import ai.bruninha.app.ia.ConfigLimites
import ai.bruninha.app.ia.Contador
import ai.bruninha.app.ia.GuardaUsoAndroid
import ai.bruninha.app.ia.Privacidade
import ai.bruninha.app.ia.Provedores
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/** Limites por dia, uso de hoje e "Dados pessoais em serviços grátis". */
@Composable
fun SecaoLimites(config: ConfigLimites, aoMudar: (ConfigLimites) -> Unit, privadoGratis: Boolean, aoMudarPrivado: (Boolean) -> Unit) {
    val contexto = LocalContext.current
    val a = ajustes()
    var confirmar by remember { mutableStateOf(false) }
    var volta by remember { mutableStateOf(0) }
    LifecycleResumeEffect(contexto) {
        volta++
        onPauseOrDispose { }
    }
    val usos = remember(volta, a.provedor, a.reserva) {
        val contador = Contador(GuardaUsoAndroid(contexto))
        listOf(a.provedor, a.reserva).filter { it.isNotEmpty() }.distinct().map { it to contador.uso(it) }
    }

    Painel("Limites da IA") {
        usos.forEach { (id, u) ->
            Nota("Hoje em ${Provedores.de(id)?.nome ?: id}: ${u.pedidos} pedidos e ${u.letras} letras.")
        }
        Nota("Vale para cada serviço, e zera à meia-noite. Serviço na sua própria rede não conta.")
        Escolha(
            "Pedidos por dia",
            listOf(
                Opcao("-1", "Padrão", "1500 nos grátis e 3000 nos pagos"), Opcao("50", "50"), Opcao("200", "200"),
                Opcao("500", "500"), Opcao("1500", "1500"), Opcao("0", "Sem limite"),
            ),
            config.pedidosDia.toString(),
            { aoMudar(config.copy(pedidosDia = it.toInt())) },
        )
        Escolha(
            "Letras por dia",
            listOf(
                Opcao("-1", "Padrão", "20 milhões nos grátis e 40 milhões nos pagos"), Opcao("100000", "100 mil"),
                Opcao("1000000", "1 milhão"), Opcao("5000000", "5 milhões"), Opcao("0", "Sem limite"),
            ),
            config.letrasDia.toString(),
            { aoMudar(config.copy(letrasDia = it.toInt())) },
        )
        Escolha(
            "Tempo máximo de uma resposta",
            listOf(15, 30, 60, 90).map { Opcao(it.toString(), "$it segundos") },
            config.segundos.toString(),
            { aoMudar(config.copy(segundos = it.toInt())) },
        )
        Escolha(
            "Tamanho máximo de uma resposta",
            listOf(Opcao("400", "Curta", "400 letras"), Opcao("1000", "Média", "1000 letras"), Opcao("2000", "Longa", "2000 letras")),
            config.letrasResposta.toString(),
            { aoMudar(config.copy(letrasResposta = it.toInt())) },
        )
    }
    Painel("Dados pessoais") {
        Interruptor(
            "Dados pessoais em serviços grátis",
            privadoGratis,
            { if (it) confirmar = true else aoMudarPrivado(false) },
            "Desligado, texto da tela, arquivos, e-mails e agenda só vão a serviços pagos ou da sua rede.",
        )
        Nota("Chaves, senhas, códigos, cartão, CPF e e-mail reconhecidos são tirados antes de enviar. É um filtro, não uma garantia.")
    }
    if (confirmar) {
        Confirmar("Enviar dados pessoais?", Privacidade.AVISO, "Permitir", { confirmar = false }, { aoMudarPrivado(true) })
    }
}
