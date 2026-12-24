package ai.bruninha.app.dados

import ai.bruninha.app.base.Ajustes
import ai.bruninha.app.habilidades.RegrasScripts
import ai.bruninha.app.habilidades.Script
import ai.bruninha.app.ia.Provedores
import ai.bruninha.app.rede.Endereco
import ai.bruninha.app.rede.Enderecos
import org.json.JSONArray
import org.json.JSONObject

/*
 * Levar os ajustes e os scripts para outro celular num arquivo JSON. Chaves e tokens nunca entram:
 * eles moram no cofre, que este arquivo não lê.
 */
object Transferir {
    const val MAXIMO_BYTES = 200_000
    private const val MARCA = "bruninha"

    /**
     * Ficam como estão neste celular: dependem de permissão ou cadastro daqui, ou afrouxariam uma proteção
     * (um arquivo não pode liberar a casa com a tela bloqueada nem desligar o "só a minha voz").
     */
    private val SO_DAQUI = setOf("primeiroUsoFeito", "bolha", "porNome", "soDono", "casaBloqueada")

    private val NOMES = mapOf(
        "nome" to "Nome", "cor" to "Cor", "idioma" to "Idioma", "voz" to "Voz", "velocidade" to "Velocidade da voz",
        "falarRespostas" to "Falar as respostas", "pronuncias" to "Pronúncias", "ouvirSemInternet" to "Ouvir sem internet",
        "provedor" to "Provedor de IA", "modelo" to "Modelo de IA", "enderecoIa" to "Endereço da IA (para onde vai a conversa)",
        "haEndereco" to "Endereço da casa", "haAgente" to "Agente da casa", "ouvirPelaCasa" to "Ouvir pela casa",
        "avisarCasa" to "Avisar a casa ao ouvir", "personalidade" to "Personalidade", "cidade" to "Cidade",
        "seguirS" to "Segundos ouvindo de novo", "respostaS" to "Segundos para responder a ela",
        "interromper" to "Interromper pela voz", "somNome" to "Som ao entender o nome", "conversaPelaCasa" to "Conversar pela casa", "portaoComSenha" to "Portão com palavra-chave", "fecharRapido" to "Fechar depois do comando", "fundoChamada" to "Transparência do fundo", "pontoEscuta" to "Ponto ao lado da bateria", "confirmaRapida" to "Confirmar com a voz do celular",
        "reserva" to "Provedor reserva", "reservaModelo" to "Modelo reserva",
        "apelidos" to "Apelidos", "sensibilidade" to "Sensibilidade do nome", "redeFlutuante" to "Rede flutuante",
        "visaoModelo" to "Modelo de visão", "haReservas" to "Agentes reservas da casa",
        "iaPedidosDia" to "Pedidos à IA por dia", "iaLetrasDia" to "Letras à IA por dia", "iaSegundos" to "Tempo máximo da IA",
        "iaLetrasResposta" to "Tamanho máximo da resposta", "idiomaResposta" to "Idioma das respostas",
        "eventoOuvindo" to "Evento ao começar a ouvir", "eventoFim" to "Evento ao terminar", "acenderTela" to "Aparecer com a tela bloqueada",
        "leve" to "Modo leve", "transparencia" to "Transparência", "historico" to "Guardar histórico", "maximo" to "Mensagens no histórico",
        "dias" to "Dias de histórico", "lugar" to "Posição da rede", "tamanho" to "Tamanho da rede", "telaAcesa" to "Tela acesa na conversa",
    )

    fun exportar(a: Ajustes, scripts: List<Script>, tela: AjustesTela): String {
        val ajustes = JSONObject(a.paraJson())
        SO_DAQUI.forEach { ajustes.remove(it) }
        return JSONObject().put(MARCA, 1).put("ajustes", ajustes).put("tela", tela.paraJson())
            .put("scripts", JSONArray(escreverScripts(scripts))).toString()
    }

    /** O que o arquivo faria. [scripts]: só os novos ou diferentes, já conferidos. */
    class Importacao(
        val ajustes: Ajustes,
        val tela: AjustesTela,
        val scripts: List<Script>,
        val mudancas: List<String>,
        val recusados: List<String>,
    )

    /** null = não é um arquivo de ajustes daqui. Não muda nada: só confere. */
    fun importar(texto: String, atual: Ajustes, scripts: List<Script>, tela: AjustesTela): Importacao? {
        if (texto.length > MAXIMO_BYTES) return null
        val tudo = runCatching { JSONObject(texto) }.getOrNull() ?: return null
        if ((tudo.opt(MARCA) as? Number)?.toInt() != 1) return null
        val recusados = mutableListOf<String>()

        val junto = JSONObject(atual.paraJson())
        val vindos = tudo.optJSONObject("ajustes")
        if (vindos != null) {
            for (campo in NOMES.keys) if (campo !in SO_DAQUI && vindos.has(campo)) junto.put(campo, vindos.opt(campo))
        }
        var novo = ajustesDeJson(junto.toString())
        // O que o ajustesDeJson não confere: endereços e provedores.
        fun endereco(dito: String, antes: String, campo: String): String {
            if (dito == antes || dito.isEmpty()) return dito
            val certo = Enderecos.conferir(dito) as? Endereco.Valido
            if (certo != null) return certo.url
            recusados += "${NOMES[campo]}: endereço não aceito."
            return antes
        }
        fun provedor(dito: String, antes: String, campo: String): String {
            if (dito == antes || dito.isEmpty() || Provedores.de(dito) != null) return dito
            recusados += "${NOMES[campo]}: desconhecido."
            return antes
        }
        novo = novo.copy(
            haEndereco = endereco(novo.haEndereco, atual.haEndereco, "haEndereco"),
            enderecoIa = endereco(novo.enderecoIa, atual.enderecoIa, "enderecoIa"),
            provedor = provedor(novo.provedor, atual.provedor, "provedor"),
            reserva = provedor(novo.reserva, atual.reserva, "reserva"),
        )
        val novaTela = AjustesTela.de(tudo.optJSONObject("tela"), tela)

        val mudancas = mutableListOf<String>()
        comparar(JSONObject(atual.paraJson()), JSONObject(novo.paraJson()), mudancas)
        comparar(tela.paraJson(), novaTela.paraJson(), mudancas)

        val aceitos = mutableListOf<Script>()
        val chaves = scripts.map { RegrasScripts.chave(it.nome) }.toMutableSet()
        val lista = tudo.optJSONArray("scripts")
        for (s in lerScripts(lista?.toString())) {
            val nome = RegrasScripts.limparNome(s.nome)
            val passos = s.passos.map { it.trim() }
            val k = RegrasScripts.chave(nome)
            val motivo = RegrasScripts.motivoDoNome(nome, novo.nome)
                ?: RegrasScripts.motivoDaLista(passos, novo.nome)
                ?: if (k !in chaves && chaves.size >= RegrasScripts.MAX_SCRIPTS) "Não cabem mais scripts." else null
            if (motivo != null) {
                // O nome recusado não é repetido: pode ser justamente o que está proibido.
                recusados += "Um script ficou de fora. $motivo"
                continue
            }
            val antigo = scripts.firstOrNull { RegrasScripts.chave(it.nome) == k }
            if (antigo?.passos == passos || aceitos.any { RegrasScripts.chave(it.nome) == k }) continue
            chaves += k
            aceitos += Script(nome, passos)
            // Os passos aparecem antes do sim: são ordens que a casa vai cumprir.
            mudancas += "${if (antigo == null) "Script novo" else "Script trocado"} “$nome”: ${passos.joinToString("; ")}"
        }
        return Importacao(novo, novaTela, aceitos, mudancas, recusados)
    }

    private fun comparar(antes: JSONObject, depois: JSONObject, mudancas: MutableList<String>) {
        for ((campo, rotulo) in NOMES) {
            if (!depois.has(campo)) continue
            val a = antes.opt(campo)
            val d = depois.opt(campo)
            if (a.toString() == d.toString()) continue
            mudancas += if (campo == "pronuncias") "$rotulo: lista trocada" else "$rotulo: ${mostrar(a)} → ${mostrar(d)}"
        }
    }

    private fun mostrar(v: Any?): String = when (v) {
        true -> "sim"
        false -> "não"
        null, "" -> "vazio"
        else -> v.toString().take(80)
    }
}
