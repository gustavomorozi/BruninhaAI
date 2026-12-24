package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import kotlin.math.roundToInt

/** Brilho e mudo; as leituras são o que o Android confirmou. */
interface Visor {
    fun podeMudarBrilho(): Boolean
    fun pedirPermissaoBrilho(): Boolean
    /** 0 a 100, ou null. */
    fun brilho(): Int?
    fun porBrilho(porcento: Int): Int?
    fun porMudo(mudo: Boolean): Boolean
}

/** Brilho, mudo e "me escuta". O app não mexe na tela dos outros aplicativos, e diz isso a quem pedir. */
class AcoesDaTela(private val visor: Visor) : Habilidade {
    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val t = normalizar(pedido.texto, pedido.nome)
        if (ESCUTA.matches(t)) return RespostaLocal("Pode falar.", espera = true)
        if (NAO_FACO.any { it.matches(t) }) {
            return RespostaLocal("Isso eu não faço: o aplicativo não mexe na tela dos outros aplicativos.")
        }
        val preso = pedido.bloqueado
        brilho(t, preso)?.let { return it }
        val mudo = when {
            MUDO.matches(t) -> true
            SOM.matches(t) -> false
            else -> return null
        }
        if (preso) return RespostaLocal.DESBLOQUEIE
        return RespostaLocal(
            if (!visor.porMudo(mudo)) "Não consegui mudar o som do celular."
            else if (mudo) "Som de mídia do celular no mudo." else "O som do celular voltou.",
        )
    }

    private fun brilho(t: String, preso: Boolean): RespostaLocal? {
        if (LER_BRILHO.matches(t)) {
            if (preso) return RespostaLocal.DESBLOQUEIE
            val atual = visor.brilho() ?: return RespostaLocal("Não consegui ler o brilho.")
            return RespostaLocal("O brilho da tela está em $atual%.")
        }
        val passo = PASSO.matchEntire(t)
        val alvo = if (passo == null) POR.matchEntire(t)?.groupValues?.get(1) ?: return null else ""
        if (preso) return RespostaLocal.DESBLOQUEIE
        if (!visor.podeMudarBrilho()) {
            return RespostaLocal(
                if (visor.pedirPermissaoBrilho()) "Preciso de permissão para mudar o brilho. Abri a tela: ligue e peça de novo."
                else "Preciso de permissão para mudar o brilho. Libere nos ajustes da assistente.",
            )
        }
        val falhou = RespostaLocal("Não consegui mudar o brilho.")
        val valor = when {
            passo != null -> {
                val verbo = passo.groupValues[1]
                val sobe = verbo.startsWith("aument") || verbo.startsWith("sob") || verbo == "suba"
                (visor.brilho() ?: return falhou) + if (sobe) 20 else -20
            }
            alvo == "maximo" -> 100
            alvo == "minimo" -> 1
            alvo == "metade" || alvo == "meio" -> 50
            else -> alvo.toDouble().roundToInt()
        }.coerceIn(1, 100)
        val ficou = visor.porBrilho(valor) ?: return falhou
        return RespostaLocal("Brilho da tela em $ficou%.")
    }

    private companion object {
        val ESCUTA = Regex("""me (?:escuta|escute|ouve|ouca)(?: aqui)?|escuta aqui""")

        private const val APARELHO = """(?:celular|telefone)"""
        private const val DA_TELA = """(?: (?:da tela|do (?:meu )?$APARELHO)(?: do $APARELHO)?)?"""
        private const val SOBE_DESCE =
            """aumenta|aumentar|aumente|sobe|subir|suba|abaixa|abaixar|abaixe|baixa|baixar|baixe|diminui|diminuir|diminua|reduz|reduzir|reduza"""
        val LER_BRILHO = Regex("""(?:qual(?: e)? ?(?:o )?|como (?:esta|ta) o )brilho$DA_TELA""")
        val PASSO = Regex("""($SOBE_DESCE) (?:(?:um pouco|mais) )?(?:o )?brilho$DA_TELA(?: (?:um pouco|mais))?""")
        val POR = Regex(
            """(?:(?:coloca|colocar|coloque|bota|botar|bote|poe|por|ponha|deixa|deixe|ajusta|ajustar|ajuste|muda|mudar|mude|$SOBE_DESCE) )?""" +
                """(?:o )?brilho$DA_TELA (?:(?:em|para|pra|a|no|na) (?:o )?)?(maximo|minimo|metade|meio|\d{1,3})(?: ?(?:%|por cento))?""",
        )
        val MUDO = Regex(
            """(?:silencia|silenciar|silencie|muta|mutar|mute) (?:o )?(?:meu )?$APARELHO|""" +
                """(?:coloca|coloque|poe|ponha|bota|deixa|deixe) (?:o )?(?:meu )?$APARELHO (?:no )?mudo""",
        )
        val SOM = Regex(
            """(?:volta|voltar|liga|ligar|ligue|ativa|ativar|devolve) o som do (?:meu )?$APARELHO|""" +
                """(?:tira|tire|tirar) (?:(?:o )?(?:meu )?$APARELHO )?do mudo|desmuta (?:o )?$APARELHO""",
        )

        /** Pedidos que precisariam mexer na tela: respondidos com um não claro, para a IA não fingir que fez. */
        val NAO_FACO = listOf(
            Regex(
                """(?:bloqueia|bloqueie|bloquear|trava|travar) (?:a )?tela(?: do $APARELHO)?|(?:bloqueia|bloqueie|bloquear) (?:o )?(?:meu )?$APARELHO|""" +
                    """(?:apaga|apagar|desliga|desligar) a tela do $APARELHO""",
            ),
            Regex("""voltar|volta(?:r)? (?:a|uma) tela|(?:volta (?:para |pra )?(?:a )?)?tela anterior"""),
            Regex("""(?:rola|role|rolar)(?: a (?:tela|pagina))?(?: (?:para|pra) (?:baixo|cima))?|(?:desce|sobe) a pagina"""),
            Regex("""(?:(?:vai|volta|ir|voltar) (?:para|pra) )?(?:a )?(?:tela inicial|tela de inicio)|(?:vai|ir|volta|voltar) (?:para o|pro|ao) inicio"""),
            Regex("""(?:mostra|mostrar|abre|abrir) (?:os )?(?:apps|aplicativos) recentes"""),
            Regex(
                """(?:tira|tire|tirar|faz|faca) (?:um |uma )?(?:print|captura)(?: (?:da|de) tela)?|print (?:da )?tela|""" +
                    """captura (?:a |de |da )?tela|(?:printa|capture) (?:a )?tela""",
            ),
        )
    }
}
