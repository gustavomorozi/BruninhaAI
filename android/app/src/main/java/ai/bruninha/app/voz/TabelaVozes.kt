package ai.bruninha.app.voz

import ai.bruninha.app.base.Genero

// Nem o Android nem o Home Assistant informam o sexo da voz: só dá para saber pelo nome.
// Entram apenas as vozes conhecidas; o resto fica sem indicação.
private val FEMININAS_ANDROID = listOf(
    "pt-br-x-afs", "pt-br-x-pte",
    "en-us-x-sfg", "en-us-x-tpf", "en-us-x-tpc", "en-us-x-iob", "en-us-x-iog",
)
private val MASCULINAS_ANDROID = listOf("pt-br-x-ptd", "en-us-x-iom", "en-us-x-iol", "en-us-x-tpd")

private val FEMININAS_CASA = setOf(
    // Microsoft
    "francisca", "brenda", "elza", "giovanna", "leila", "leticia", "manuela", "thalita", "yara",
    "aria", "jenny", "michelle", "emma", "ava", "sara", "nancy", "amber", "ashley", "cora", "elizabeth", "monica",
    // Google
    "zephyr", "kore", "leda", "aoede", "callirrhoe", "autonoe", "despina", "erinome", "laomedeia", "achernar",
    "gacrux", "pulcherrima", "vindemiatrix", "sulafat",
)
private val MASCULINAS_CASA = setOf(
    "antonio", "donato", "fabio", "humberto", "julio", "nicolau", "valerio",
    "christopher", "guy", "eric", "roger", "steffan", "andrew", "brian", "davis", "tony", "jason", "brandon", "jacob",
    "puck", "charon", "fenrir", "orus", "enceladus", "iapetus", "umbriel", "algieba", "algenib", "rasalgethi",
    "alnilam", "schedar", "achird", "zubenelgenubi", "sadachbia", "sadaltager",
)

/** Voz do Android, pelo nome técnico ou pelos recursos declarados. */
fun generoAndroid(nome: String, recursos: Set<String> = emptySet()): Genero {
    val n = nome.lowercase()
    val tudo = recursos.map { it.lowercase() } + n
    fun conhecida(lista: List<String>) = lista.any { n == it || n.startsWith("$it-") || n.startsWith("$it#") }
    return when {
        tudo.any { "female" in it } || conhecida(FEMININAS_ANDROID) -> Genero.FEMININA
        tudo.any { MALE.containsMatchIn(it) } || conhecida(MASCULINAS_ANDROID) -> Genero.MASCULINA
        else -> Genero.DESCONHECIDO
    }
}

private val MALE = Regex("(^|[^a-z])male([^a-z]|$)")

/** Voz da casa, pelo primeiro nome: "Francisca (calm)". */
fun generoDaCasa(nome: String): Genero = when (nome.trim().lowercase().takeWhile { it.isLetter() }) {
    in FEMININAS_CASA -> Genero.FEMININA
    in MASCULINAS_CASA -> Genero.MASCULINA
    else -> Genero.DESCONHECIDO
}

/** "Voz feminina 2": o Android só dá nomes técnicos às vozes. */
fun nomeDeVoz(genero: Genero, numero: Int): String =
    listOf("Voz", genero.nome.lowercase(), "$numero").filter { it.isNotEmpty() }.joinToString(" ")

/** Quem gera a voz, a partir do motor no Home Assistant ("tts.edge_tts"). */
fun origemDaCasa(motor: String): String {
    val id = motor.removePrefix("tts.").lowercase()
    val quem = when {
        "edge" in id -> "Microsoft"
        id == "home_assistant_cloud" || id == "cloud" -> "Home Assistant Cloud"
        "google_translate" in id -> "Google Tradutor"
        "google" in id || "gemini" in id -> "Google"
        "piper" in id -> "Piper"
        else -> id.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }
    }
    return "$quem, pela sua casa"
}

/** "Francisca" de "pt-BR-FranciscaNeural". */
fun nomeDaCasa(id: String, idioma: String): String =
    id.removePrefix("$idioma-").removeSuffix("Neural").removeSuffix("Multilingual").ifEmpty { id }
