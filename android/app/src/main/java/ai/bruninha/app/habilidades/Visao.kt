package ai.bruninha.app.habilidades

import ai.bruninha.app.base.FalhaIa
import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.nucleo.Rota
import ai.bruninha.app.seguranca.FiltroTrancas
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** A câmera aberta na tela do Modo Visão. */
interface CameraDoModo {
    /** JPEG já reduzido, só em memória; null = não deu. */
    suspend fun foto(): ByteArray?
    /** Frente/trás. false = o aparelho não deixou. */
    suspend fun trocar(): Boolean
    /** false = essa câmera não tem lanterna ou ela não respondeu. */
    suspend fun lanterna(ligar: Boolean): Boolean
}

/** Ligado ou não, e a câmera enquanto a tela está à vista. Nada disso é salvo. */
class ModoVisao {
    val ligado = MutableStateFlow(false)
    val camera = MutableStateFlow<CameraDoModo?>(null)
}

/**
 * Vai no começo da lista de habilidades: liga, desliga e responde perguntas sobre o que se vê.
 * [resto] vai no fim: com o modo ligado, as perguntas que ninguém mais quis também levam uma foto.
 */
class Visao(
    private val modo: ModoVisao,
    /** O ajuste "permitir o Modo Visão". */
    private val permitida: () -> Boolean,
    /** Há tela do app na frente? */
    private val naTela: () -> Boolean,
    /** Manda a foto e a pergunta ao provedor. @throws FalhaIa */
    private val olhar: suspend (ByteArray, String) -> String,
    private val esperaCameraMs: Long = 5_000,
) : Habilidade {
    private val filtro = FiltroTrancas()
    /** Número da conversa em que ofereci ligar a câmera. */
    private var ofereci = -1

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        if (filtro.citaTranca(pedido.texto)) return null
        val t = normalizar(pedido.texto, pedido.nome)
        val oferta = continua && ofereci == pedido.conversa
        ofereci = -1
        if (oferta && SIM.matches(t)) return livre(pedido) { ligar() }
        if (oferta && DESISTE.matches(t)) return RespostaLocal("Certo, a câmera fica desligada.")

        if (LIGA.matches(t)) return livre(pedido) { ligar() }
        if (SAI.matches(t)) return livre(pedido) { desligar() }
        val ligado = modo.ligado.value
        if (DESLIGA.matches(t)) return if (ligado) livre(pedido) { desligar() } else null // desligada, pode ser a câmera da casa

        if (!ligado) {
            if (!MOSTRANDO.containsMatchIn(t) || !PERGUNTA.containsMatchIn(t) || daCasa(pedido) || Rota.citaAparelho(t)) return null
            return livre(pedido) {
                if (!permitida()) {
                    RespostaLocal(DESLIGADO_NOS_AJUSTES)
                } else {
                    ofereci = pedido.conversa
                    RespostaLocal("Para ver, preciso ligar a câmera. Quer que eu ligue o Modo Visão?", espera = true)
                }
            }
        }

        val camera = modo.camera.value
        if (camera != null) {
            if (TROCA.matches(t)) {
                return livre(pedido) { RespostaLocal(if (camera.trocar()) "Troquei a câmera." else "Não consegui trocar a câmera.") }
            }
            // Com a câmera aberta, a lanterna é a dela: a do sistema falharia.
            val acender = ACENDE.matches(t)
            if (acender || APAGA.matches(t)) {
                return livre(pedido) {
                    RespostaLocal(
                        if (camera.lanterna(acender)) "Lanterna ${if (acender) "ligada" else "desligada"}."
                        else "Essa câmera não deixou usar a lanterna.",
                    )
                }
            }
        }
        if (!VISUAL.containsMatchIn(t) || !PERGUNTA.containsMatchIn(t) || daCasa(pedido)) return null
        return livre(pedido) { ver(pedido.texto) }
    }

    val resto: Habilidade = object : Habilidade {
        override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
            // Sem a tela da câmera à vista, a conversa segue como sempre.
            if (!modo.ligado.value || modo.camera.value == null) return null
            if (filtro.citaTranca(pedido.texto) || daCasa(pedido) || Rota.citaAparelho(pedido.texto)) return null
            val t = normalizar(pedido.texto, pedido.nome)
            // Só pergunta leva foto: "obrigado" não manda nada a ninguém.
            if (!PERGUNTA.containsMatchIn(t) && !pedido.texto.trim().endsWith("?")) return null
            return livre(pedido) { ver(pedido.texto) }
        }
    }

    private fun daCasa(p: PedidoLocal) = Rota.pedeCasa(p.texto, p.nome)

    private inline fun livre(pedido: PedidoLocal, acao: () -> RespostaLocal) =
        if (pedido.bloqueado) RespostaLocal.DESBLOQUEIE else acao()

    private suspend fun ligar(): RespostaLocal {
        if (!permitida()) return RespostaLocal(DESLIGADO_NOS_AJUSTES)
        modo.ligado.value = true
        if (!naTela()) return RespostaLocal("Abra o aplicativo para a câmera aparecer.")
        return RespostaLocal(
            if (esperarCamera() != null) "Modo Visão ligado. O que quer que eu veja?"
            else "A câmera ainda não abriu. Se o Android pedir permissão, toque em permitir.",
        )
    }

    private fun desligar(): RespostaLocal {
        val estava = modo.ligado.value
        modo.ligado.value = false
        return RespostaLocal(if (estava) "Saí do Modo Visão." else "O Modo Visão já está desligado.")
    }

    private suspend fun esperarCamera() = withTimeoutOrNull(esperaCameraMs) { modo.camera.filterNotNull().first() }

    private suspend fun ver(pergunta: String): RespostaLocal {
        if (!permitida()) return RespostaLocal(DESLIGADO_NOS_AJUSTES)
        val camera = (if (naTela()) esperarCamera() else null)
            ?: return RespostaLocal("Não estou vendo nada agora. Abra o aplicativo, na tela da câmera.")
        val foto = camera.foto() ?: return RespostaLocal("Não consegui tirar a foto agora.")
        return try {
            RespostaLocal(olhar(foto, pergunta))
        } catch (e: FalhaIa) {
            RespostaLocal(e.message.orEmpty())
        }
    }

    private companion object {
        const val DESLIGADO_NOS_AJUSTES = "O Modo Visão está desligado. Para usar, permita nos ajustes, em Visão."

        val LIGA = Regex(
            """(?:(?:liga|ligue|ligar|ativa|ative|ativar|abre|abra|abrir|entra|entre|entrar|inicia|inicie|iniciar) )?(?:(?:o|no) )?modo visao|""" +
                """(?:liga|ligue|ligar|ativa|ative|ativar) a camera""",
        )
        val SAI = Regex(
            """(?:desliga|desligue|desligar|desativa|desative|desativar|fecha|feche|fechar) o modo visao|(?:sai|saia|sair) (?:do )?modo visao""",
        )
        val DESLIGA = Regex("""(?:desliga|desligue|desligar|desativa|desative|desativar|fecha|feche|fechar) a camera""")
        val TROCA = Regex("""(?:troca|troque|trocar|vira|vire|virar|muda|mude|mudar) (?:a |de )?camera""")
        val ACENDE = Regex("""(?:liga|ligue|ligar|acende|acenda|acender) a lanterna""")
        val APAGA = Regex("""(?:desliga|desligue|desligar|apaga|apague|apagar) a lanterna""")
        val SIM = Regex("""(?:sim|quero|pode|pode sim|pode ligar|liga|ligue|claro|isso|ok|manda)""")

        /** Começo de pergunta ou de "olha isso". */
        val PERGUNTA = Regex(
            """^(?:(?:me )?(?:diz|diga|fala) )?(?:o que|que|qual|quais|quem|como|quanto|quantos|quantas|onde|por que|para que|pra que|sera|""" +
                """isso|isto|esse|essa|tem|le|leia|ler|ve|ver|olha|olhe|veja|descreve|descreva|analisa|analise|identifica|identifique|""" +
                """esta|estou|to|posso|e|eh)\b""",
        )
        val VISUAL = Regex(
            """\b(?:isso|isto|nisso|nisto|disso|disto|vendo|voce ve|segurando|mostrando|escrito|na minha mao|na camera|na imagem|como estou)\b|""" +
                """\b(?:o que|que [a-z]+|qual|quem) (?:e|eh) (?:esse|essa|este|esta)\b""",
        )
        val MOSTRANDO = Regex(
            """\b(?:(?:estou|to|tou) (?:te )?(?:mostrando|segurando)|te mostrando|voce (?:esta|ta) vendo|na minha mao)\b""",
        )
    }
}
