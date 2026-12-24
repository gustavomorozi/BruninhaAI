package ai.bruninha.app.ui

import ai.bruninha.app.base.VOZ_DA_CASA
import ai.bruninha.app.BuildConfig
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.rede.Enderecos
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

enum class Secao(val titulo: String, val resumo: String) {
    APARENCIA("Aparência", "Nome, cor e personalidade"),
    VOZ("Voz", "Idioma, voz e microfone"),
    NOME("Chamar pelo nome", "Falar sem tocar no celular"),
    CASA("Casa", "Home Assistant"),
    LEMBRETES("Lembretes e memória", "O que ela avisa e o que sabe de você"),
    HABILIDADES("O que ela faz no celular", "Cidade, agenda e exemplos"),
    SCRIPTS("Scripts temporários", "Várias ordens da casa de uma vez"),
    CONVERSA("Conversa", "Provedor de IA, chave e modelo"),
    CELULAR("No celular", "Assistente do aparelho e botão flutuante"),
    PRIVACIDADE("Privacidade", "O que sai do celular e as chaves salvas"),
    SOBRE("Sobre", "Versão e limites"),
}

@Composable
fun TelaAjustes(aoVoltar: () -> Unit) {
    var secao by rememberSaveable { mutableStateOf<Secao?>(null) }
    val voltar: () -> Unit = {
        if (secao == null) {
            aoVoltar()
        } else {
            secao = null
        }
    }
    BackHandler(onBack = voltar)
    Box(Modifier.fillMaxSize().fundo(LocalPaleta.current), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotaoIcone(Icones.Voltar, "Voltar", voltar)
                Text(
                    secao?.titulo ?: "Ajustes", Modifier.weight(1f).semantics { heading() },
                    color = LocalPaleta.current.acento, style = Letra.titulo,
                )
            }
            key(secao) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    when (secao) {
                        null -> Secao.entries.forEach { s -> Item(s) { secao = s } }
                        Secao.APARENCIA -> {
                            Painel("Aparência") {
                                CampoNome()
                                SeletorCor()
                            }
                            SecaoIcone()
                            SecaoPersonalidade()
                        }
                        Secao.VOZ -> SecaoVoz(completo = true)
                        Secao.CASA -> SecaoCasa(completo = true)
                        Secao.NOME -> {
                            SecaoNome()
                            SecaoVozDono()
                        }
                        Secao.LEMBRETES -> SecaoLembretes()
                        Secao.HABILIDADES -> SecaoHabilidades()
                        Secao.SCRIPTS -> SecaoScripts()
                        Secao.CONVERSA -> SecaoConversa()
                        Secao.CELULAR -> SecaoCelular()
                        Secao.PRIVACIDADE -> SecaoPrivacidade()
                        Secao.SOBRE -> SecaoSobre()
                    }
                }
            }
        }
    }
}

@Composable
private fun Item(s: Secao, aoTocar: () -> Unit) {
    val p = LocalPaleta.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(Canto).border(1.dp, p.linha, Canto)
            .clickable(role = Role.Button, onClick = aoTocar).testTag("secao-${s.name}").padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(s.titulo)
            Nota(s.resumo)
        }
        Icon(Icones.Baixo, null, Modifier.size(20.dp).rotate(-90f), tint = p.acento)
    }
}

@Composable
private fun SecaoPrivacidade() {
    val app = app()
    val a = ajustes()
    val escopo = rememberCoroutineScope()
    var confirmar by remember { mutableStateOf(false) }
    var recado by remember { mutableStateOf("") }
    val casa = a.haEndereco.takeIf { it.isNotEmpty() }?.let { Enderecos.destinoDe(it) }
    val ia = Provedores.de(a.provedor)

    Painel("O que sai do celular") {
        Fato(
            "Sua voz",
            when {
                a.ouvirPelaCasa && casa != null -> "O áudio vai para o seu Home Assistant ($casa), que o transforma em texto."
                a.ouvirSemInternet -> "Peço ao Android para entender no próprio aparelho. Se ele não souber, pode usar o serviço de voz do celular."
                else -> "O serviço de voz do celular, como o do Google ou da Samsung, transforma o áudio em texto e pode enviá-lo à internet."
            } + " A trava de portões só age depois disso, sobre o texto.",
        )
        Fato(
            "Pedidos da casa",
            if (casa == null) "Nada: nenhuma casa conectada." else "O texto vai para o seu Home Assistant ($casa). O agente dele pode usar um serviço de fora.",
        )
        Fato(
            "Conversa",
            (if (ia == null) "Nenhum provedor escolhido." else "O texto e as últimas falas da conversa vão para ${ia.nome}. Evite dizer senhas e números de cartão.") +
                if (casa == null) "" else " Antes, o que você fala na conversa também é tentado como uma frase da casa, no Home Assistant.",
        )
        Fato("Voz da resposta", if (a.voz.startsWith(VOZ_DA_CASA) && casa != null) "O texto vai para o Home Assistant, que gera a voz e pode usar um serviço de fora, como o da Microsoft ou do Google." else "Gerada pela voz do aparelho; algumas vozes usam a internet.")
        Fato("Para nós", "Nada. O aplicativo não tem servidor, conta, anúncio nem estatística.")
    }
    Painel("Chaves") {
        Nota("Ficam cifradas neste celular, nunca aparecem na tela e só são enviadas ao endereço para o qual foram salvas.")
        Botao("Apagar todas as chaves", { confirmar = true }, Modifier.fillMaxWidth(), Tipo.PERIGO)
        Recado(recado)
    }
    if (confirmar) {
        Confirmar("Apagar todas as chaves?", "A casa e a conversa param de funcionar até você colar as chaves de novo.", "Apagar tudo", { confirmar = false }, {
            escopo.launch {
                recado = if (noCofre { app.cofre.apagarTudo() } != null) "Chaves apagadas deste celular." else "Não consegui apagar. Tente de novo."
            }
        })
    }
}

@Composable
private fun Fato(titulo: String, texto: String) {
    Column(Modifier.semantics(mergeDescendants = true) { }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(titulo)
        Nota(texto)
    }
}

@Composable
private fun SecaoSobre() {
    val app = app()
    Painel("BruninhaAI") {
        Text("Versão ${BuildConfig.VERSION_NAME}")
        Nota("Código aberto. Funciona sozinho no celular, sem computador nem servidor nosso.")
    }
    Painel("Limites") {
        Nota("Pedidos que citam portões, portas, garagens e fechaduras são barrados aqui, sem opção de liberar. Um script ou apelido com outro nome pode passar: não exponha portões ao Assist.")
        Nota("A conversa por IA só conversa: não abre aplicativos, não cria lembretes e pode errar.")
        Nota("Para chamar sem tocar, ligue “Chamar pelo nome” nos ajustes.")
        Nota("A conversa some quando o aplicativo é encerrado.")
    }
    Botao("Refazer os primeiros passos", { app.guarda.mudar { it.copy(primeiroUsoFeito = false) } }, Modifier.fillMaxWidth())
}
