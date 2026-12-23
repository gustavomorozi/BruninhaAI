package ai.bruninha.app.voz

// O Android não informa o sexo da voz: só dá para saber pelo nome. Aqui entram apenas as vozes
// do Google conhecidas com segurança; o resto fica sem indicação.
private val FEMININAS_GOOGLE = listOf(
    "pt-br-x-afs",
    "en-us-x-sfg",
    "en-us-x-tpf",
    "en-us-x-tpc",
    "en-us-x-iob",
    "en-us-x-iog",
)

/** Decidido pelo nome (ou pelos recursos declarados), não por informação oficial. */
fun vozFeminina(nome: String, recursos: Set<String> = emptySet()): Boolean {
    val n = nome.lowercase()
    return "female" in n || recursos.any { "female" in it.lowercase() } ||
        FEMININAS_GOOGLE.any { n == it || n.startsWith("$it-") || n.startsWith("$it#") }
}

/** [motor] só quando há vozes de mais de um motor para escolher. */
fun nomeDeVoz(feminina: Boolean, numero: Int, precisaInternet: Boolean, motor: String? = null): String {
    val base = if (feminina) "Voz feminina $numero" else "Voz $numero"
    val extras = listOfNotNull("internet".takeIf { precisaInternet }, motor)
    return if (extras.isEmpty()) base else "$base (${extras.joinToString(", ")})"
}
