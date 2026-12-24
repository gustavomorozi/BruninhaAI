package ai.bruninha.app.habilidades

import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.seguranca.FiltroTrancas
import java.text.Normalizer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

data class AppInstalado(val nome: String, val pacote: String)

/** Volume de mídia em passos do aparelho. */
data class Volume(val atual: Int, val maximo: Int) {
    val porcento get() = if (maximo <= 0) 0 else (atual * 100f / maximo).roundToInt()
}

data class Bateria(val porcento: Int, val carregando: Boolean)

enum class Midia { TOCAR, PAUSAR, PROXIMA, ANTERIOR }

enum class TelaSistema(val nome: String) {
    GERAL("as configurações"), WIFI("as configurações de Wi-Fi"), BLUETOOTH("as configurações de Bluetooth"),
    SOM("as configurações de som"), TELA("as configurações de tela"), BATERIA("as configurações de bateria"),
    APPS("a lista de aplicativos"),
}

/** O que o celular sabe fazer. Cada resposta é o que o Android confirmou, não o que foi pedido. */
interface Celular {
    fun apps(): List<AppInstalado>
    /** false = o Android não deixou abrir. */
    fun abrirApp(pacote: String): Boolean
    fun abrirSite(url: String): Boolean
    fun abrirAjustes(tela: TelaSistema): Boolean
    fun volume(): Volume?
    /** O volume lido depois da mudança, ou null se não deu. */
    fun porVolume(passo: Int): Volume?
    fun tocando(): Boolean
    /** true = confirmado; false = não aconteceu; null = enviado, mas não dá para conferir. */
    suspend fun midia(comando: Midia): Boolean?
    suspend fun lanterna(ligar: Boolean): Boolean
    fun bateria(): Bateria?
}

private val MARCAS = Regex("""\p{Mn}+""")
private val PONTUACAO = Regex("""[^a-z0-9%./ ]+|(?<![a-z0-9])[./]|[./](?![a-z0-9])""")
private val ESPACOS = Regex(""" {2,}""")
private val ANTES = Regex(
    """^(?:(?:oi|ola|ei|hey|e|entao|agora|ai|por favor|por gentileza|voce|pode|poderia|consegue|da para|da pra|quero que voce|quero que) )+""",
)
private val DEPOIS = Regex("""(?: (?:por favor|por gentileza|para mim|pra mim|agora|ai))+$""")

/** Minúsculas, sem acento nem pontuação, sem o nome da assistente e sem cortesias nas pontas. */
internal fun normalizar(texto: String, nome: String): String {
    fun limpo(s: String) = ESPACOS.replace(
        PONTUACAO.replace(MARCAS.replace(Normalizer.normalize(s.take(300).lowercase(), Normalizer.Form.NFD), ""), " "), " ",
    ).trim()
    var t = limpo(texto)
    val chamada = limpo(nome)
    if (chamada.isNotEmpty()) t = t.replace(Regex("""^(?:(?:oi|ola|ei|hey) )?${Regex.escape(chamada)}(?: |$)"""), "")
    return DEPOIS.replace(ANTES.replace(t, ""), "")
}

internal val DESISTE = Regex("""(?:nao|nenhum|nenhuma|cancela|cancelar|deixa|deixa pra la|deixa para la|esquece)""")

/** Abrir app ou site, volume, música, lanterna, bateria, hora e configurações do próprio celular. */
class AcoesCelular(
    private val celular: Celular,
    private val agora: () -> LocalDateTime = LocalDateTime::now,
) : Habilidade {
    private var opcoes: List<AppInstalado> = emptyList()
    private var conversa = -1
    private val filtro = FiltroTrancas()

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val frase = normalizar(pedido.texto, pedido.nome)
        val pendentes = opcoes.takeIf { continua && conversa == pedido.conversa }.orEmpty()
        val preso = pedido.bloqueado
        // Com a tela bloqueada nada muda, nem a pergunta que ficou aberta.
        if (!preso) opcoes = emptyList()
        if (pendentes.isNotEmpty()) escolher(frase, pendentes, preso)?.let { return it }

        // "no celular" diz que é comigo; o que sobra tem de ser um comando inteiro, sem cômodo nem aparelho.
        val t = CELULAR.replace(frase, "").trim()
        val citou = t != frase
        return relogio(t) ?: bateria(t) ?: lanterna(t, preso) ?: volume(t, citou, preso) ?: midia(t, citou, preso) ?: ajustes(t, preso)
            ?: abrir(t, pedido.conversa, preso)
    }

    private fun resposta(fala: String) = RespostaLocal(fala)

    /** Chamado só depois de saber que o pedido é daqui: bloqueado, nem lê nem age. */
    private inline fun livre(preso: Boolean, acao: () -> RespostaLocal) = if (preso) RespostaLocal.DESBLOQUEIE else acao()

    private fun relogio(t: String): RespostaLocal? {
        val dia = DIA.matchEntire(t)
        return when {
            HORA.matches(t) -> agora().let { resposta(horaFalada(it.hour, it.minute)) }
            dia != null -> {
                val amanha = dia.groupValues.any { it == "amanha" }
                val data = agora().plusDays(if (amanha) 1 else 0).format(DATA)
                resposta("${if (amanha) "Amanhã" else "Hoje"} é $data.")
            }
            else -> null
        }
    }

    private fun horaFalada(hora: Int, minuto: Int): String {
        val inicio = if (hora <= 1) "É" else "São"
        return if (minuto == 0) "$inicio $hora ${if (hora <= 1) "hora" else "horas"}." else "$inicio $hora e $minuto."
    }

    private fun bateria(t: String): RespostaLocal? {
        if (!BATERIA.matches(t)) return null
        val b = celular.bateria() ?: return resposta("Não consegui ler a bateria.")
        return resposta("A bateria está em ${b.porcento}%" + if (b.carregando) ", carregando." else ".")
    }

    private suspend fun lanterna(t: String, preso: Boolean): RespostaLocal? {
        val ligar = when {
            LIGA_LANTERNA.matches(t) -> true
            DESLIGA_LANTERNA.matches(t) -> false
            else -> return null
        }
        if (preso) return RespostaLocal.DESBLOQUEIE
        val estado = if (ligar) "ligada" else "desligada"
        return resposta(
            if (celular.lanterna(ligar)) "Lanterna $estado."
            else "Não consegui ${if (ligar) "ligar" else "desligar"} a lanterna.",
        )
    }

    private fun volume(t: String, citou: Boolean, preso: Boolean): RespostaLocal? {
        // "o som" sozinho costuma ser o aparelho de som da casa.
        val v = if (citou) t.replace(Regex("""\bsom\b"""), "volume") else t
        if (citou && MUDO.matches(t)) return livre(preso) { mudar { 0 } }
        if (LER_VOLUME.matches(v)) {
            if (preso) return RespostaLocal.DESBLOQUEIE
            val atual = celular.volume() ?: return resposta("Não consegui ler o volume.")
            return resposta("O volume do celular está em ${atual.porcento}%.")
        }
        PASSO.matchEntire(v)?.let { m ->
            val sinal = if (m.groupValues[1].startsWith("aument") || m.groupValues[1] in SOBE) 1 else -1
            val quanto = m.groupValues[2].toIntOrNull() ?: 10
            return livre(preso) { mudar { atual -> atual.atual + sinal * maxOf(1, (atual.maximo * quanto / 100f).roundToInt()) } }
        }
        val alvo = POR_VOLUME.matchEntire(v)?.groupValues?.get(1) ?: return null
        if (preso) return RespostaLocal.DESBLOQUEIE
        return mudar { atual ->
            when (alvo) {
                "maximo" -> atual.maximo
                "minimo" -> 1
                "metade", "meio" -> (atual.maximo / 2f).roundToInt()
                "mudo", "zero" -> 0
                else -> (atual.maximo * alvo.toInt().coerceAtMost(100) / 100f).roundToInt()
            }
        }
    }

    private fun mudar(como: (Volume) -> Int): RespostaLocal {
        val falhou = resposta("Não consegui mudar o volume do celular.")
        val antes = celular.volume() ?: return falhou
        val alvo = como(antes).coerceIn(0, antes.maximo)
        if (alvo == antes.atual) return resposta("O volume do celular já está em ${antes.porcento}%.")
        val depois = celular.porVolume(alvo) ?: return falhou
        if (depois.atual == antes.atual) return falhou
        return resposta("Volume do celular em ${depois.porcento}%.")
    }

    private suspend fun midia(t: String, citou: Boolean, preso: Boolean): RespostaLocal? {
        val comando = when {
            TOCAR.matches(t) -> Midia.TOCAR
            PAUSAR.matches(t) -> Midia.PAUSAR
            PROXIMA.matches(t) -> Midia.PROXIMA
            ANTERIOR.matches(t) -> Midia.ANTERIOR
            else -> return null
        }
        // Nada tocando aqui: a música deve ser de uma caixa da casa.
        if (!citou && comando != Midia.TOCAR && !celular.tocando()) return null
        if (preso) return RespostaLocal.DESBLOQUEIE
        if (comando == Midia.PAUSAR && !celular.tocando()) return resposta("Não há nada tocando no celular.")
        val certo = celular.midia(comando)
        return resposta(
            when {
                certo == false && comando == Midia.TOCAR -> "Não começou a tocar. Abra o aplicativo de música primeiro."
                certo == false -> "Não consegui controlar a música."
                comando == Midia.TOCAR && certo == true -> "Tocando."
                comando == Midia.PAUSAR && certo == true -> "Pausado."
                comando == Midia.PROXIMA -> "Pedi a próxima música."
                comando == Midia.ANTERIOR -> "Pedi a música anterior."
                else -> "Enviei o comando, mas não dá para conferir."
            },
        )
    }

    private fun ajustes(t: String, preso: Boolean): RespostaLocal? {
        val m = AJUSTES.matchEntire(t) ?: return null
        val tela = when (m.groupValues[1].replace(" ", "")) {
            "", "android" -> TelaSistema.GERAL
            "wifi" -> TelaSistema.WIFI
            "bluetooth" -> TelaSistema.BLUETOOTH
            "som" -> TelaSistema.SOM
            "tela" -> TelaSistema.TELA
            "bateria" -> TelaSistema.BATERIA
            else -> TelaSistema.APPS
        }
        return livre(preso) { resposta(if (celular.abrirAjustes(tela)) "Abrindo ${tela.nome}." else NAO_ABRIU) }
    }

    private fun abrir(t: String, qual: Int, preso: Boolean): RespostaLocal? {
        val m = ABRIR.matchEntire(t) ?: return null
        val (artigo, tipo, alvo) = m.destructured
        val site = alvo.replace(" ponto ", ".").replace(" barra ", "/")
        if (SITE.matches(site) && !LOCAL.containsMatchIn(site)) {
            if (proibido(site)) return resposta(FiltroTrancas.RECUSA)
            if (Bancos.cita(site.replace(Regex("[./-]"), " "))) return resposta(Bancos.RECUSA)
            return livre(preso) { resposta(if (celular.abrirSite("https://$site")) "Abrindo o site." else NAO_ABRIU) }
        }
        if (tipo == "site" || COISA_DA_CASA.containsMatchIn(alvo)) return null
        if (proibido("$artigo $alvo")) return resposta(FiltroTrancas.RECUSA)
        val parecidos = parecidos(alvo, celular.apps().filterNot { proibido(it) })
        val achados = parecidos.filterNot { Bancos.eh(it.nome, it.pacote) }
        if (preso && (parecidos.isNotEmpty() || tipo.isNotEmpty())) return RespostaLocal.DESBLOQUEIE
        return when {
            achados.size == 1 -> abrirApp(achados[0])
            achados.size > 1 -> perguntar(achados.take(4), qual)
            parecidos.isNotEmpty() -> resposta(Bancos.RECUSA)
            tipo.isNotEmpty() -> resposta("Não achei esse aplicativo no celular.")
            else -> null
        }
    }

    private fun abrirApp(app: AppInstalado) =
        if (Bancos.eh(app.nome, app.pacote)) resposta(Bancos.RECUSA) else resposta(if (celular.abrirApp(app.pacote)) "Abrindo ${app.nome}." else NAO_ABRIU)

    private fun perguntar(lista: List<AppInstalado>, qual: Int): RespostaLocal {
        opcoes = lista
        conversa = qual
        val nomes = lista.map { it.nome }
        return RespostaLocal("Achei ${nomes.dropLast(1).joinToString(", ")} e ${nomes.last()}. Qual deles?", espera = true)
    }

    private fun escolher(frase: String, lista: List<AppInstalado>, preso: Boolean): RespostaLocal? {
        if (DESISTE.matches(frase)) return livre(preso) { resposta("Tudo bem.") }
        val t = frase.replace(Regex("""^(?:(?:abre|abra|abrir) )?(?:(?:o|a) )?"""), "")
        val ordem = listOf("primeiro", "segundo", "terceiro", "quarto").indexOf(t)
        lista.getOrNull(ordem)?.let { return livre(preso) { abrirApp(it) } }
        val igual = lista.filter { junto(it.nome) == t.replace(" ", "") }
        return (igual.singleOrNull() ?: parecidos(t, lista).singleOrNull())?.let { livre(preso) { abrirApp(it) } }
    }

    private fun junto(nome: String) = normalizar(nome, "").replace(" ", "")

    private fun parecidos(alvo: String, apps: List<AppInstalado>): List<AppInstalado> {
        val liso = alvo.replace(" ", "")
        if (liso.length < 2) return emptyList()
        val unicos = apps.distinctBy { it.pacote }
        val iguais = unicos.filter { junto(it.nome) == liso }
        if (iguais.isNotEmpty()) return iguais.take(1)
        val palavras = alvo.split(" ")
        val contem = unicos.filter { app ->
            val nome = normalizar(app.nome, "").split(" ")
            liso.length >= 3 && palavras.all { p -> nome.any { it == p || (p.length >= 4 && it.startsWith(p)) } }
        }
        if (contem.isNotEmpty()) return contem.sortedBy { it.nome.length }
        val folga = if (liso.length >= 8) 2 else if (liso.length >= 5) 1 else 0
        return unicos.filter { folga > 0 && distancia(junto(it.nome), liso) <= folga }
    }

    private fun proibido(texto: String) = filtro.citaTranca(texto) || ACESSO.containsMatchIn(normalizar(texto, ""))

    private fun proibido(app: AppInstalado) = proibido(app.nome) || ACESSO.containsMatchIn(app.pacote.lowercase().replace('.', ' '))

    private fun distancia(a: String, b: String): Int {
        var linha = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val nova = IntArray(b.length + 1).also { it[0] = i }
            for (j in 1..b.length) {
                nova[j] = minOf(nova[j - 1] + 1, linha[j] + 1, linha[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            linha = nova
        }
        return linha[b.length]
    }

    private companion object {
        const val NAO_ABRIU = "O Android não deixou abrir agora. Abra a assistente na tela e peça de novo."

        val DATA: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("pt-BR"))
        val CELULAR = Regex("""(?:^| )(?:(?:do|no|pelo|neste|nesse|deste|desse|o|ao) (?:(?:meu|seu) )?)(?:celular|telefone)(?= |$)""")
        val HORA = Regex("""(?:(?:me )?(?:diz|diga|fala) )?(?:que horas (?:sao|sao agora|tem)|que hora e|quantas horas sao|as horas|qual(?: e)? ?a hora(?: certa)?)""")
        val DIA = Regex(
            """(?:(?:me )?(?:diz|diga|fala) )?(?:que dia(?: da semana| do mes)?|que data|qual(?: e)? ?(?:a )?data(?: de)?|qual(?: e)? ?o dia(?: de)?) """ +
                """(?:e |eh |sera )?(hoje|amanha)""",
        )
        val BATERIA = Regex(
            """(?:(?:como (?:esta|ta) |qual(?: e)? ?(?:o nivel da |a porcentagem da |a carga da )?|quanto (?:tem |ainda tem )?de |quanta |ver |nivel da )""" +
                """(?:a )?)?bateria(?: (?:tem|resta|ainda tem|esta|ta))?""",
        )
        val LIGA_LANTERNA = Regex("""(?:(?:liga|ligar|ligue|acende|acender|acenda|ativa|ativar|ative) )?(?:a )?lanterna""")
        val DESLIGA_LANTERNA =
            Regex("""(?:desliga|desligar|desligue|apaga|apagar|apague|desativa|desativar|desative) (?:a )?lanterna""")

        val SOBE = setOf("sobe", "subir", "suba")
        val MUDO = Regex("""(?:silencia|silenciar|silencie|muta|mutar|mute|deixa mudo|coloca no mudo|poe no mudo)""")
        val LER_VOLUME = Regex("""(?:qual(?: e)? ?(?:o )?volume|como (?:esta|ta) o volume|em quanto (?:esta|ta) o volume)""")
        val PASSO = Regex(
            """(aumenta|aumentar|aumente|sobe|subir|suba|abaixa|abaixar|abaixe|baixa|baixar|baixe|diminui|diminuir|diminua|reduz|reduzir|reduza)""" +
                """ (?:(?:um pouco|mais) )?(?:o )?volume(?: (?:um pouco|mais)| em (\d{1,3}) ?(?:%|por cento)?)?""",
        )
        val POR_VOLUME = Regex(
            """(?:(?:coloca|colocar|coloque|bota|botar|bote|poe|por|ponha|deixa|deixe|ajusta|ajustar|ajuste|muda|mudar|mude|""" +
                """aumenta|aumentar|aumente|sobe|subir|suba|abaixa|abaixar|abaixe|baixa|baixar|baixe|diminui|diminuir|diminua) )?""" +
                """(?:o )?volume (?:(?:em|para|pra|a|no|na) (?:o )?)?(maximo|minimo|metade|meio|mudo|zero|\d{1,3})(?: ?(?:%|por cento))?""",
        )

        private const val MUSICA = """(?:(?:a|essa|uma) )?musica"""
        val TOCAR = Regex(
            """(?:toca|tocar|toque|continua|continuar|continue|retoma|retomar|retome|solta|soltar) $MUSICA|""" +
                """(?:da |dar )?play(?: na musica)?""",
        )
        val PAUSAR = Regex("""(?:pausa|pausar|pause)(?: $MUSICA| o video)?|(?:para|parar|pare) (?:de tocar(?: $MUSICA)?|$MUSICA)""")
        val PROXIMA = Regex(
            """(?:(?:toca|passa|vai) (?:para |pra )?)?(?:a )?proxima (?:musica|faixa)|(?:pula|pular|pule|passa|passar|troca|trocar) (?:de |a |essa |esta )?(?:musica|faixa)""",
        )
        val ANTERIOR = Regex(
            """(?:(?:toca|volta) (?:para |pra )?)?(?:a )?(?:musica|faixa) anterior|volta (?:a |uma )?(?:musica|faixa)""",
        )
        val AJUSTES = Regex(
            """(?:abre|abra|abrir) (?:as )?(?:configuracoes|configuracao)(?: (?:de|do|da|dos) (android|wi ?fi|bluetooth|som|tela|bateria|aplicativos|apps))?""",
        )
        val ABRIR = Regex("""(?:abre|abra|abrir|inicia|iniciar|inicie) (?:(o|a|os|as) )?(?:(app|aplicativo|site) )?(?:(?:do|da) )?(.{1,60})""")
        val SITE = Regex("""(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}(?:/[a-z0-9./%-]*)?""")
        val LOCAL = Regex("""\.(?:local|lan|home|internal|localdomain|localhost|arpa)(?:/|$)""")
        val COISA_DA_CASA = Regex("""\b(?:cortinas?|persianas?|toldos?|janelas?|luz|luzes|registro|valvula|torneira|cofre)\b""")

        /** Aplicativos que abrem acessos, mesmo sem "portão" no nome. */
        val ACESSO = Regex("""\b(?:locks?|smartlock|gates?|doors?|garage|myq|yale|portaria|portao|fechadura|interfone|videoporteiro)\b""")
    }
}
