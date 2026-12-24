package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.nucleo.Rota
import ai.bruninha.app.seguranca.FiltroTrancas
import java.time.LocalDateTime

data class EventoNovo(val titulo: String, val inicio: LocalDateTime, val minutos: Long = 60, val diaInteiro: Boolean = false)

private val MARCAR = setOf(
    "cria", "crie", "criar", "marca", "marque", "marcar", "agenda", "agende", "agendar", "adiciona", "adicione",
    "adicionar", "coloca", "coloque", "colocar", "bota", "bote", "poe", "ponha", "anota", "anote",
)
/** "reunião" e "consulta" fazem parte do título; "evento" e "compromisso" não. */
private val NOMES = setOf("evento", "compromisso", "reuniao", "consulta")
private val ANTES_DO_NOME = setOf("um", "uma", "o", "a", "novo", "nova", "outro", "outra", "para", "pra", "mim", "me", "ai")

/** Abre a agenda preenchida; quem salva é a pessoa. */
class Eventos(
    private val abrirAgenda: (EventoNovo) -> Boolean,
    private val agora: () -> LocalDateTime = LocalDateTime::now,
) : Habilidade {
    private class Pendente(val titulo: String, val trecho: String, val conversa: Int)

    private var pendente: Pendente? = null
    private val filtro = FiltroTrancas()

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        if (filtro.citaTranca(pedido.texto)) return null
        val p = semCortesia(palavras(pedido.texto), pedido.nome)
        val novo = separar(p)
        val anterior = pendente
        if (novo == null) {
            if (anterior == null || !continua || anterior.conversa != pedido.conversa) return null
            if (pedido.bloqueado) return RespostaLocal.DESBLOQUEIE
            pendente = null
            if (DESISTE.matches(normalizar(pedido.texto, pedido.nome))) return RespostaLocal("Tudo bem.")
            if (Rota.pedeCasa(pedido.texto, pedido.nome)) return null
            val (resto, inteiro) = semDiaTodo(p)
            val l = QuandoFalado.ler("${anterior.trecho} ${junta(resto)}${if (inteiro) " às 12 horas" else ""}".trim(), agora(), Modo.RESPOSTA)
            return l.quando?.let { abrir(anterior.titulo, it, inteiro) }
        }
        if (pedido.bloqueado) return RespostaLocal.DESBLOQUEIE
        val (nome, palavrasDoEvento) = novo
        val (resto, inteiro) = semDiaTodo(palavrasDoEvento)
        val l = QuandoFalado.ler(junta(resto) + if (inteiro) " às 12 horas" else "", agora())
        val titulo = titulo(nome, l.resto)
        val quando = l.quando
        if (quando == null) {
            pendente = Pendente(titulo, l.trecho, pedido.conversa)
            return RespostaLocal("Para que dia e horário?", espera = true)
        }
        pendente = null
        return abrir(titulo, quando, inteiro)
    }

    private fun junta(l: List<Palavra>) = l.joinToString(" ") { it.original }

    private fun semDiaTodo(p: List<Palavra>): Pair<List<Palavra>, Boolean> {
        val i = p.indices.firstOrNull { p[it].n == "dia" && p.getOrNull(it + 1)?.n in setOf("todo", "inteiro") }
            ?: return p to false
        val de = if (p.getOrNull(i - 1)?.n == "o") i - 1 else i
        return p.take(de) + p.drop(i + 2) to true
    }

    /** O tipo dito ("reuniao", "") e o que sobra da frase; null = não é pedido de marcar. */
    private fun separar(p: List<Palavra>): Pair<Palavra?, List<Palavra>>? {
        if (p.firstOrNull()?.n !in MARCAR) return null
        var resto = p.drop(1)
        val i = resto.indices.firstOrNull { j ->
            resto[j].n in setOf("na", "no") && (resto.getOrNull(j + 1)?.n in setOf("agenda", "calendario") ||
                resto.getOrNull(j + 1)?.n in setOf("minha", "meu") && resto.getOrNull(j + 2)?.n in setOf("agenda", "calendario"))
        }
        if (i != null) resto = resto.take(i) + resto.drop(i + if (resto[i + 1].n in setOf("minha", "meu")) 3 else 2)
        val j = resto.indexOfFirst { it.n in NOMES }
        if (j >= 0) {
            val antes = resto.take(j)
            val soltas = palavras(QuandoFalado.ler(junta(antes), agora()).resto).all { it.n in ANTES_DO_NOME }
            if (soltas) return resto[j] to (antes.filterNot { it.n in ANTES_DO_NOME } + resto.drop(j + 1))
        }
        return if (i != null) null to resto else null
    }

    private fun titulo(nome: Palavra?, sobra: String): String {
        var p = palavras(sobra)
        val doTitulo = nome != null && nome.n in setOf("reuniao", "consulta")
        val soltas = if (doTitulo) setOf("que", "chamada") else setOf("que", "de", "do", "da", "para", "pra", "no", "na", "em", "chamado", "chamada")
        while (p.isNotEmpty() && p.first().n in soltas) p = p.drop(1)
        while (p.isNotEmpty() && p.last().n in setOf("de", "para", "pra", "no", "na", "em", "as", "a")) p = p.dropLast(1)
        val texto = junta(p).trim(' ', ',', '.', ':', ';')
        val completo = if (doTitulo) "${nome.original} $texto".trim() else texto.ifEmpty { "Compromisso" }
        return completo.replaceFirstChar { it.uppercase() }.take(150)
    }

    private fun abrir(titulo: String, quando: LocalDateTime, inteiro: Boolean): RespostaLocal {
        if (!abrirAgenda(EventoNovo(titulo, quando, diaInteiro = inteiro))) {
            return RespostaLocal("Não consegui abrir a agenda neste celular.")
        }
        val dito = descreverQuando(quando, Repeticao.NENHUMA, agora()).let { if (inteiro) it.substringBefore(" às ") + ", o dia todo" else it }
        return RespostaLocal("Abri a agenda preenchida: $titulo, $dito. Toque em salvar; só fica marcado depois disso.")
    }
}
