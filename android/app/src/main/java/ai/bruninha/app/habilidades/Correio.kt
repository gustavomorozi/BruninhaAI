package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.seguranca.FiltroTrancas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URLEncoder
import java.time.LocalDate

/** Nome da senha de app no Cofre; o destino é o servidor ([Servidor.destino]). */
const val SENHA_CORREIO = "correio"

data class ContaCorreio(val ligado: Boolean = false, val servidor: String = "imap.gmail.com", val usuario: String = "")

interface GuardaCorreio {
    fun conta(): ContaCorreio
    fun salvar(conta: ContaCorreio)
}

/** Só IMAP com TLS; sem porta, 993. */
data class Servidor(val host: String, val porta: Int) {
    val destino get() = "imaps://$host:$porta"
}

private val HOST = Regex("""([a-z0-9](?:[a-z0-9.-]{0,251}[a-z0-9])?)(?::(\d{1,5}))?""")

fun lerServidor(texto: String): Servidor? {
    val m = HOST.matchEntire(texto.trim().lowercase()) ?: return null
    val porta = m.groupValues[2].ifEmpty { "993" }.toInt()
    return if (porta in 1..65535) Servidor(m.groupValues[1], porta) else null
}

data class Email(val de: String, val assunto: String, val data: LocalDate?)

data class NaoLidos(val total: Int, val ultimos: List<Email>)

/** [mensagem] pode ser mostrada: sem senha nem resposta do servidor. */
class FalhaCorreio(mensagem: String) : Exception(mensagem)

interface CaixaDeEntrada {
    /** Os [maximo] não lidos mais recentes, sem marcar como lidos. @throws FalhaCorreio, IOException */
    suspend fun naoLidos(servidor: Servidor, usuario: String, senha: String, maximo: Int = 5): NaoLidos
}

private fun codificar(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

private val ENDERECO = Regex("""[A-Za-z0-9._+-]{1,64}@[A-Za-z0-9-]{1,63}(?:\.[A-Za-z0-9-]{1,63}){1,5}""")

/** Tudo codificado: o texto ditado não vira cópia oculta nem outro campo. */
fun mailto(para: String, assunto: String, corpo: String): String {
    val campos = listOf("subject" to assunto, "body" to corpo).filter { it.second.isNotEmpty() }
        .joinToString("&") { "${it.first}=${codificar(it.second)}" }
    val destino = if (ENDERECO.matches(para)) codificar(para).replace("%40", "@") else ""
    return "mailto:$destino" + if (campos.isEmpty()) "" else "?$campos"
}

internal data class Rascunho(val para: String, val dito: String, val assunto: String, val corpo: String)

private val ESCREVER = setOf(
    "escreve", "escreva", "escrever", "manda", "mande", "mandar", "envia", "envie", "enviar", "redige", "redija",
    "cria", "crie", "criar", "faz", "faca", "prepara", "prepare",
)

internal fun lerRascunho(p: List<Palavra>): Rascunho? {
    if (p.firstOrNull()?.n !in ESCREVER) return null
    var i = 1
    while (i < p.size && p[i].n in setOf("um", "uma", "o", "novo", "rascunho", "de")) i++
    i += when {
        p.getOrNull(i)?.n in setOf("email", "mail") -> 1
        p.getOrNull(i)?.n == "e" && p.getOrNull(i + 1)?.n == "mail" -> 2
        else -> return null
    }
    var resto = p.drop(i)
    fun junta(l: List<Palavra>) = l.joinToString(" ") { it.original }.trim(' ', ',', '.', ':', ';')
    /** Primeira marca encontrada: posição e quantas palavras ela ocupa. */
    fun marca(l: List<Palavra>, marcas: List<String>): Pair<Int, Int>? = l.indices.firstNotNullOfOrNull { j ->
        marcas.map { it.split(" ") }.firstOrNull { m -> m.indices.all { l.getOrNull(j + it)?.n == m[it] } }?.let { j to it.size }
    }
    var corpo = ""
    marca(resto, listOf("dizendo que", "dizendo", "falando que", "falando", "escrito", "que diz", "com a mensagem", "com o texto"))?.let { (j, n) ->
        corpo = junta(resto.drop(j + n))
        resto = resto.take(j)
    }
    var assunto = ""
    marca(resto, listOf("com o assunto", "com assunto", "assunto", "sobre"))?.let { (j, n) ->
        assunto = junta(resto.drop(j + n))
        resto = resto.take(j)
    }
    if (resto.firstOrNull()?.n in setOf("para", "pra", "pro", "ao", "a")) resto = resto.drop(1)
    val dito = junta(resto)
    val endereco = dito.replace(Regex("""(?i) +arroba +"""), "@").replace(Regex("""(?i) +ponto +"""), ".")
    val para = if (ENDERECO.matches(endereco)) endereco.lowercase() else ""
    return Rascunho(para, if (para.isEmpty()) dito.take(80) else "", assunto.take(200), corpo.take(2000))
}

/** Lê remetente, assunto e data dos não lidos (nada vai para a IA) e abre rascunhos; nunca envia. */
class Correio(
    private val guarda: GuardaCorreio,
    /** A senha do cofre para este destino, ou null. */
    private val senha: (String) -> String?,
    private val caixa: CaixaDeEntrada,
    private val rascunho: (String) -> Boolean,
    private val hoje: () -> LocalDate = LocalDate::now,
) : Habilidade {
    private val filtro = FiltroTrancas()

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        if (filtro.citaTranca(pedido.texto)) return null
        val novo = lerRascunho(semCortesia(palavras(pedido.texto), pedido.nome))
        if (novo == null && !LER.matches(normalizar(pedido.texto, pedido.nome))) return null
        if (pedido.bloqueado) return RespostaLocal.DESBLOQUEIE
        return RespostaLocal(if (novo != null) abrir(novo) else ler())
    }

    private fun abrir(r: Rascunho): String {
        if (!rascunho(mailto(r.para, r.assunto, r.corpo))) return "Não consegui abrir um aplicativo de e-mail."
        val falta = if (r.para.isNotEmpty()) "" else if (r.dito.isEmpty()) " Escolha o destinatário." else " Não sei o endereço de ${r.dito}: escolha o destinatário."
        return "Abri o rascunho no aplicativo de e-mail.$falta Confira e toque em enviar; eu não envio nada sozinha."
    }

    /** null = desligado ou incompleto. */
    private suspend fun buscar(maximo: Int): NaoLidos? {
        val conta = withContext(Dispatchers.IO) { guarda.conta() }
        if (!conta.ligado || conta.usuario.isBlank()) return null
        val servidor = lerServidor(conta.servidor) ?: return null
        val chave = withContext(Dispatchers.IO) { senha(servidor.destino) } ?: return null
        return caixa.naoLidos(servidor, conta.usuario.trim(), chave, maximo)
    }

    private suspend fun ler(): String {
        val r = try {
            buscar(5) ?: return "A leitura de e-mail está desligada ou incompleta. Abra E-mail nos ajustes."
        } catch (e: FalhaCorreio) {
            return e.message.orEmpty()
        } catch (_: IOException) {
            return "Não consegui falar com o servidor de e-mail."
        }
        if (r.total == 0) return "Você não tem e-mails não lidos."
        val itens = r.ultimos.mapIndexed { i, e ->
            val dia = when (e.data) {
                null -> ""
                hoje() -> ", de hoje"
                hoje().minusDays(1) -> ", de ontem"
                else -> ", do dia %02d/%02d".format(e.data.dayOfMonth, e.data.monthValue)
            }
            // Em voz alta, sem contar o que o banco escreveu.
            val dito = if (Bancos.cita("${e.de} ${e.assunto}")) "um aviso de banco" else "${e.de}, ${e.assunto.ifEmpty { "sem assunto" }}"
            "${i + 1}: $dito$dia"
        }
        return "${contagem(r.total)} " + itens.joinToString(". ") + "."
    }

    private fun contagem(n: Int) = if (n == 1) "Você tem 1 e-mail não lido." else "Você tem $n e-mails não lidos."

    /** Uma frase para o resumo do dia; null = a leitura está desligada. */
    suspend fun paraResumo(): String? = try {
        buscar(0)?.let { if (it.total == 0) "Nenhum e-mail não lido." else contagem(it.total) }
    } catch (_: FalhaCorreio) {
        "Não consegui ler os e-mails."
    } catch (_: IOException) {
        "Não consegui ler os e-mails."
    }

    private companion object {
        private const val MAIL = """(?:e ?)?mails?"""
        val LER = Regex(
            """(?:tenho|chegou|chegaram|tem|ha|recebi) (?:(?:algum|alguma|um|uns) )?$MAIL(?: novos?| nao lidos?)?(?: para mim| hoje| no gmail)?|""" +
                """(?:le|leia|ler|ve|ver|veja|mostra|mostre|checa|cheque|verifica|verifique|confere|confira|olha|olhe|quais(?: sao)?) """ +
                """(?:(?:os|o|meus|meu|a|minha|ultimos|ultimo|novos) ){0,3}(?:$MAIL|caixa de entrada)(?: novos?| nao lidos?| de hoje)?|""" +
                """(?:os )?meus $MAIL(?: novos| nao lidos)?|$MAIL (?:novos?|nao lidos?)""",
        )
    }
}
