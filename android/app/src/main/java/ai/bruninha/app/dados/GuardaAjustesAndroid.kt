package ai.bruninha.app.dados

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.base.GuardaAjustes
import ai.bruninha.app.base.Pronuncia
import ai.bruninha.app.voz.limparPronuncias
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

private val COR = Regex("#[0-9a-fA-F]{6}")
private val PERSONALIDADES = setOf("calorosa", "direta", "divertida")
private val IDIOMAS = setOf("pt-BR", "en-US")

fun Ajustes.paraJson(): String = JSONObject()
    .put("primeiroUsoFeito", primeiroUsoFeito)
    .put("nome", nome)
    .put("cor", cor)
    .put("idioma", idioma)
    .put("voz", voz)
    // O JSONObject recusa número não finito.
    .put("velocidade", if (velocidade.isFinite()) velocidade.toDouble() else 1.0)
    .put("falarRespostas", falarRespostas)
    .put(
        "pronuncias",
        JSONArray().also { l -> pronuncias.forEach { l.put(JSONObject().put("escrita", it.escrita).put("fala", it.fala).put("ativa", it.ativa)) } },
    )
    .put("ouvirSemInternet", ouvirSemInternet)
    .put("provedor", provedor)
    .put("modelo", modelo)
    .put("enderecoIa", enderecoIa)
    .put("haEndereco", haEndereco)
    .put("haAgente", haAgente)
    .put("ouvirPelaCasa", ouvirPelaCasa)
    .put("avisarCasa", avisarCasa)
    .put("bolha", bolha)
    .put("personalidade", personalidade)
    .put("cidade", cidade)
    .put("seguirS", seguirS)
    .put("respostaS", respostaS)
    .put("interromper", interromper)
    .put("somNome", somNome)
    .put("conversaPelaCasa", conversaPelaCasa)
    .put("portaoComSenha", portaoComSenha)
    .put("fecharRapido", fecharRapido)
    .put("fundoChamada", fundoChamada)
    .put("pontoEscuta", pontoEscuta)
    .put("confirmaRapida", confirmaRapida)
    .put("reserva", reserva)
    .put("reservaModelo", reservaModelo)
    .put("porNome", porNome)
    .put("apelidos", apelidos)
    .put("sensibilidade", sensibilidade)
    .put("casaBloqueada", casaBloqueada)
    .put("soDono", soDono)
    .put("redeFlutuante", redeFlutuante)
    .put("transparencia", transparencia)
    .put("visao", visao)
    .put("visaoModelo", visaoModelo)
    .put("haReservas", haReservas)
    .put("privadoGratis", privadoGratis)
    .put("iaPedidosDia", iaPedidosDia)
    .put("iaLetrasDia", iaLetrasDia)
    .put("iaSegundos", iaSegundos)
    .put("iaLetrasResposta", iaLetrasResposta)
    .put("skillsFonte", skillsFonte)
    .put("skillsLigadas", skillsLigadas)
    .put("idiomaResposta", idiomaResposta)
    .put("eventoOuvindo", eventoOuvindo)
    .put("eventoFim", eventoFim)
    .put("acenderTela", acenderTela)
    .toString()

/** Nunca falha: o que faltar ou não valer fica no padrão. */
fun ajustesDeJson(texto: String?): Ajustes {
    val padrao = Ajustes()
    val o = texto?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return padrao
    fun sim(campo: String, senao: Boolean) = o.opt(campo) as? Boolean ?: senao
    fun frase(campo: String, senao: String) = o.opt(campo) as? String ?: senao
    fun numero(campo: String, faixa: IntRange, senao: Int) = (o.opt(campo) as? Number)?.toInt()?.takeIf { it in faixa } ?: senao
    val nome = Normalizer.normalize(frase("nome", padrao.nome), Normalizer.Form.NFC).trim()
    return Ajustes(
        primeiroUsoFeito = sim("primeiroUsoFeito", padrao.primeiroUsoFeito),
        nome = nome.takeIf { n -> n.length in 2..24 && n.all { it.isLetterOrDigit() || it == ' ' } } ?: padrao.nome,
        cor = frase("cor", padrao.cor).takeIf(COR::matches) ?: padrao.cor,
        idioma = frase("idioma", padrao.idioma).takeIf { it in IDIOMAS } ?: padrao.idioma,
        voz = frase("voz", padrao.voz),
        velocidade = (o.opt("velocidade") as? Number)?.toFloat()?.takeIf { it in 0.5f..2f } ?: padrao.velocidade,
        falarRespostas = sim("falarRespostas", padrao.falarRespostas),
        pronuncias = (o.opt("pronuncias") as? JSONArray)?.let(::pronunciasDe) ?: padrao.pronuncias,
        ouvirSemInternet = sim("ouvirSemInternet", padrao.ouvirSemInternet),
        provedor = frase("provedor", padrao.provedor),
        modelo = frase("modelo", padrao.modelo),
        enderecoIa = frase("enderecoIa", padrao.enderecoIa),
        haEndereco = frase("haEndereco", padrao.haEndereco),
        haAgente = frase("haAgente", padrao.haAgente),
        ouvirPelaCasa = sim("ouvirPelaCasa", padrao.ouvirPelaCasa),
        avisarCasa = sim("avisarCasa", padrao.avisarCasa),
        bolha = sim("bolha", padrao.bolha),
        personalidade = frase("personalidade", padrao.personalidade).takeIf { it in PERSONALIDADES } ?: padrao.personalidade,
        cidade = frase("cidade", padrao.cidade).trim().take(100),
        seguirS = (o.opt("seguirS") as? Number)?.toInt()?.takeIf { it in 0..60 } ?: padrao.seguirS,
        respostaS = (o.opt("respostaS") as? Number)?.toInt()?.takeIf { it in 0..60 } ?: padrao.respostaS,
        interromper = sim("interromper", padrao.interromper),
        somNome = sim("somNome", padrao.somNome),
        conversaPelaCasa = sim("conversaPelaCasa", padrao.conversaPelaCasa),
        portaoComSenha = sim("portaoComSenha", padrao.portaoComSenha),
        fecharRapido = sim("fecharRapido", padrao.fecharRapido),
        confirmaRapida = sim("confirmaRapida", padrao.confirmaRapida),
        pontoEscuta = sim("pontoEscuta", padrao.pontoEscuta),
        fundoChamada = (o.opt("fundoChamada") as? Number)?.toInt()?.takeIf { it in 0..60 } ?: padrao.fundoChamada,
        reserva = frase("reserva", padrao.reserva),
        reservaModelo = frase("reservaModelo", padrao.reservaModelo),
        porNome = sim("porNome", padrao.porNome),
        apelidos = frase("apelidos", padrao.apelidos).take(200),
        sensibilidade = (o.opt("sensibilidade") as? Number)?.toInt()?.takeIf { it in 1..5 } ?: padrao.sensibilidade,
        casaBloqueada = sim("casaBloqueada", padrao.casaBloqueada),
        soDono = sim("soDono", padrao.soDono),
        redeFlutuante = sim("redeFlutuante", padrao.redeFlutuante),
        transparencia = (o.opt("transparencia") as? Number)?.toInt()?.takeIf { it in 0..60 } ?: padrao.transparencia,
        visao = sim("visao", padrao.visao),
        visaoModelo = frase("visaoModelo", padrao.visaoModelo).trim(),
        haReservas = frase("haReservas", padrao.haReservas),
        privadoGratis = sim("privadoGratis", padrao.privadoGratis),
        iaPedidosDia = numero("iaPedidosDia", -1..1_000_000, padrao.iaPedidosDia),
        iaLetrasDia = numero("iaLetrasDia", -1..2_000_000_000, padrao.iaLetrasDia),
        iaSegundos = numero("iaSegundos", 5..90, padrao.iaSegundos),
        iaLetrasResposta = numero("iaLetrasResposta", 200..2000, padrao.iaLetrasResposta),
        skillsFonte = frase("skillsFonte", padrao.skillsFonte).trim(),
        skillsLigadas = frase("skillsLigadas", padrao.skillsLigadas),
        idiomaResposta = frase("idiomaResposta", padrao.idiomaResposta).takeIf { it in listOf("", "pt-BR", "en-US") } ?: padrao.idiomaResposta,
        eventoOuvindo = frase("eventoOuvindo", padrao.eventoOuvindo).takeIf(EVENTO::matches) ?: padrao.eventoOuvindo,
        eventoFim = frase("eventoFim", padrao.eventoFim).takeIf(EVENTO::matches) ?: padrao.eventoFim,
        acenderTela = sim("acenderTela", padrao.acenderTela),
    )
}

/** O nome entra no endereço da chamada à casa: só o que um evento do Home Assistant pode ter. */
internal val EVENTO = Regex("[A-Za-z0-9_-]{1,64}")

private fun pronunciasDe(lista: JSONArray): List<Pronuncia> = limparPronuncias(
    (0 until lista.length()).mapNotNull { lista.optJSONObject(it) }.mapNotNull {
        Pronuncia(it.opt("escrita") as? String ?: return@mapNotNull null, it.opt("fala") as? String ?: return@mapNotNull null, it.opt("ativa") as? Boolean ?: true)
    },
)

class GuardaAjustesAndroid(contexto: Context) : GuardaAjustes {
    private val prefs = contexto.applicationContext.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private val atual = MutableStateFlow(ajustesDeJson(prefs.getString(CHAVE, null)))
    override val ajustes: StateFlow<Ajustes> = atual

    override fun mudar(como: (Ajustes) -> Ajustes) {
        synchronized(atual) {
            // Passa pela mesma conferência da leitura: a tela nunca vê um valor que se perderia ao reabrir.
            val novo = ajustesDeJson(como(atual.value).paraJson())
            prefs.edit().putString(CHAVE, novo.paraJson()).apply()
            atual.value = novo
        }
    }

    private companion object {
        const val CHAVE = "json"
    }
}
