package ai.bruninha.app.ui

import ai.bruninha.app.ia.Olhos
import ai.bruninha.app.ia.Provedores
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Permitir o Modo Visão e escolher o modelo que olha as fotos. */
@Composable
fun SecaoVisao(permitida: Boolean, modelo: String, aoPermitir: (Boolean) -> Unit, aoModelo: (String) -> Unit) {
    val a = ajustes()
    val provedor = Provedores.de(a.provedor)
    Painel("Visão") {
        Interruptor(
            "Permitir o Modo Visão", permitida, aoPermitir,
            "Ela vê pela câmera e responde sobre o que você mostra. Diga “modo visão”.",
        )
        if (provedor == null) {
            Recado("Escolha primeiro um provedor de IA, em Conversa: é ele que olha as fotos.")
        } else {
            Nota(
                "Uma foto vai para ${provedor.nome} só quando você faz uma pergunta no Modo Visão. " +
                    "Nada é filmado, e o aplicativo não guarda a foto. Vale a política de dados desse provedor.",
            )
        }
        if (permitida && provedor != null) {
            val prontos = Olhos.padroes(provedor.id)
            val automatico = if (prontos.isEmpty()) "o mesmo da conversa" else prontos.joinToString(", depois ")
            if (prontos.isNotEmpty()) {
                Escolha(
                    "Modelos sugeridos",
                    listOf(Opcao("", "Automático", "Tenta um e, se falhar, o outro.")) + prontos.map { Opcao(it, it) },
                    modelo, aoModelo,
                )
            }
            // O texto vive aqui: vindo só dos ajustes, o cursor pularia ao digitar.
            var texto by remember(a.provedor, modelo in prontos) { mutableStateOf(modelo) }
            Campo(
                texto,
                {
                    texto = it
                    aoModelo(it.trim())
                },
                "Modelo de visão (vazio = automático)", dica = automatico, tipo = Texto.ENDERECO,
            )
            if (prontos.isEmpty()) Nota("O modelo precisa enxergar imagens; nem todo modelo de conversa consegue.")
        }
    }
}
