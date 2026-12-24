package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import java.time.Duration
import java.time.LocalDate

data class UsoApp(val nome: String, val minutos: Int)

interface UsoDoCelular {
    fun permitido(): Boolean
    /** null = não deu para ler. */
    suspend fun uso(dia: LocalDate): List<UsoApp>?
    /** Abre a tela de acesso de uso; false = não abriu. */
    fun pedirPermissao(): Boolean
}

/** Os mesmos números de android.app.usage.UsageEvents.Event. */
data class EventoDeUso(val pacote: String, val classe: String, val quando: Long, val tipo: Int)

private const val ABRIU = 1
private const val PAUSOU = 2
private const val TELA_APAGOU = 16
private const val PAROU = 23
private const val DESLIGOU = 26

/** Milissegundos na tela por pacote entre [inicio] e [fim]. [eventos] em ordem de hora, podendo começar antes. */
fun somarUso(eventos: List<EventoDeUso>, inicio: Long, fim: Long): Map<String, Long> {
    val abertas = HashMap<String, HashSet<String>>()
    val desde = HashMap<String, Long>()
    val total = HashMap<String, Long>()
    fun fechar(pacote: String, quando: Long) {
        val de = desde.remove(pacote) ?: return
        val ms = minOf(quando, fim) - maxOf(de, inicio)
        if (ms > 0) total[pacote] = (total[pacote] ?: 0) + ms
    }
    for (e in eventos) {
        when (e.tipo) {
            ABRIU -> {
                abertas.getOrPut(e.pacote) { HashSet() }.add(e.classe)
                desde.putIfAbsent(e.pacote, e.quando)
            }
            PAUSOU, PAROU -> abertas[e.pacote]?.let {
                it.remove(e.classe)
                // Trocar de tela dentro do mesmo app não interrompe a contagem.
                if (it.isEmpty()) fechar(e.pacote, e.quando)
            }
            TELA_APAGOU, DESLIGOU -> {
                desde.keys.toList().forEach { fechar(it, e.quando) }
                abertas.clear()
            }
        }
    }
    desde.keys.toList().forEach { fechar(it, fim) }
    return total
}

/** Tempo de tela e aplicativos mais usados. */
class UsoDeApps(private val uso: UsoDoCelular, private val hoje: () -> LocalDate = LocalDate::now) : Habilidade {
    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val t = normalizar(pedido.texto, pedido.nome).removePrefix("hoje ")
        val apps = APPS.matches(t)
        if (!apps && !TEMPO.matches(t)) return null
        if (pedido.bloqueado) return RespostaLocal.DESBLOQUEIE
        if (!uso.permitido()) {
            return RespostaLocal(
                if (uso.pedirPermissao()) "Preciso do acesso de uso. Abri a tela: ligue para a assistente e peça de novo."
                else "Preciso do acesso de uso. Libere nos ajustes da assistente.",
            )
        }
        val ontem = "ontem" in t
        val rotulo = if (ontem) "Ontem" else "Hoje"
        val lista = uso.uso(if (ontem) hoje().minusDays(1) else hoje()) ?: return RespostaLocal("Não consegui ler o uso do celular.")
        // Banco, pagamento e senhas nem aparecem.
        val usados = lista.filter { it.minutos > 0 && !Bancos.cita(it.nome) }.sortedByDescending { it.minutos }
        if (usados.isEmpty()) return RespostaLocal("Não há uso registrado ${rotulo.lowercase()}.")
        fun dizer(min: Int) = descreverDuracao(Duration.ofMinutes(min.toLong()), false)
        val mais = usados.take(if (apps) 5 else 3).joinToString("; ") { "${it.nome}, ${dizer(it.minutos)}" }
        return RespostaLocal(
            if (apps) "$rotulo os mais usados foram: $mais."
            else "$rotulo você usou o celular por cerca de ${dizer(usados.sumOf { it.minutos })}. Mais usados: $mais.",
        )
    }

    private companion object {
        private const val QUANDO = """(?: (?:hoje|ontem|no (?:meu )?celular))*"""
        val TEMPO = Regex(
            """(?:quanto(?: tempo)?(?: eu)? (?:usei|fiquei|passei) (?:(?:o|no) )?(?:meu )?(?:celular|telefone)|""" +
                """quanto tempo (?:de tela|no celular)(?: eu)?(?: (?:tive|gastei|usei|fiquei|passei))?|""" +
                """(?:qual(?: e| foi)? )?(?:o )?(?:meu )?tempo de (?:tela|uso(?: do celular)?))$QUANDO""",
        )
        val APPS = Regex(
            """(?:(?:quais|qual|que)(?: (?:sao|foram|foi|e))? )?(?:(?:os|o|meus|meu) )*(?:apps?|aplicativos?) (?:que )?(?:eu )?""" +
                """(?:mais usei|usei mais|mais usados?|mais uso|uso mais)$QUANDO""",
        )
    }
}
