package ai.bruninha.app.casa

import ai.bruninha.app.base.Acesso
import ai.bruninha.app.base.Habilidade
import ai.bruninha.app.base.PedidoLocal
import ai.bruninha.app.base.RespostaLocal
import ai.bruninha.app.habilidades.RegrasScripts
import ai.bruninha.app.habilidades.Script
import ai.bruninha.app.rede.textoLimitado
import ai.bruninha.app.seguranca.FiltroTrancas
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** O que será criado no Home Assistant, para a pessoa ver antes de dizer sim. */
class Plano(val nome: String, val slug: String, val passos: List<String>, val corpo: JSONObject)

sealed interface Planejado {
    class Pronto(val plano: Plano) : Planejado
    class Recusado(val motivo: String) : Planejado
}

/**
 * O corpo do script e a marca que prova que ele saiu daqui. A marca leva a assinatura do conteúdo: se alguém mudar
 * o script no Home Assistant, ela deixa de bater e o aplicativo não mexe mais nele. Nada precisa ficar guardado.
 */
object ScriptNaCasa {
    const val MARCA = "Criado pelo aplicativo no celular. Assinatura: "
    private const val LOCAL = "conversation.home_assistant"

    /** Só script com este começo de identificador é criado ou retirado daqui. */
    fun slug(nome: String): String? =
        RegrasScripts.chave(nome).replace(' ', '_').takeIf { it.isNotEmpty() }?.let { "celular_${it.take(60)}" }

    fun planejar(script: Script, assistente: String, idioma: String, agente: String, filtro: FiltroTrancas): Planejado {
        fun recusa(motivo: String) = Planejado.Recusado(motivo)
        if (filtro.citaTranca(script.nome) || script.passos.any(filtro::citaTranca)) {
            return recusa("Portão, porta e fechadura não vão para a casa.")
        }
        RegrasScripts.motivoDoNome(script.nome, assistente)?.let { return recusa(it) }
        RegrasScripts.motivoDaLista(script.passos, assistente)?.let { return recusa(it) }
        val slug = slug(script.nome) ?: return recusa("Esse nome eu não consigo usar na casa.")
        val reserva = agente.trim().takeIf { it.isNotEmpty() && it != LOCAL && it != "homeassistant" }
        val sequencia = JSONArray()
        script.passos.forEach { passo ->
            val segundos = RegrasScripts.segundos(passo)
            if (segundos != null) {
                sequencia.put(JSONObject().put("delay", JSONObject().put("seconds", segundos)))
            } else {
                val texto = passo.trim()
                sequencia.put(pede(texto, idioma, LOCAL).put("response_variable", "r"))
                if (reserva != null) {
                    // Só quando as frases prontas não entenderam: outro erro pode ter vindo depois de agir.
                    val nada = "{{ r.response.response_type == 'error' and r.response.data.code in ['no_intent_match', 'no_valid_targets'] }}"
                    sequencia.put(
                        JSONObject()
                            .put("if", JSONArray().put(JSONObject().put("condition", "template").put("value_template", nada)))
                            .put("then", JSONArray().put(pede(texto, idioma, reserva))),
                    )
                }
            }
        }
        val corpo = JSONObject().put("alias", script.nome).put("mode", "single").put("sequence", sequencia)
        corpo.put("description", MARCA + assinatura(corpo))
        return Planejado.Pronto(Plano(script.nome, slug, script.passos.map { it.trim() }, corpo))
    }

    private fun pede(texto: String, idioma: String, agente: String) = JSONObject().put("action", "conversation.process")
        .put("data", JSONObject().put("text", texto).put("language", idioma).put("agent_id", agente))

    /** true = saiu daqui e continua igual. */
    fun nosso(config: JSONObject): Boolean = config.optString("description") == MARCA + assinatura(config)

    fun assinatura(config: JSONObject): String {
        val semMarca = buildString {
            config.keys().asSequence().filter { it != "description" }.sorted().forEach {
                escrever(it)
                escrever(config.opt(it))
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(semMarca.encodeToByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }

    /** Sempre na mesma ordem, qualquer que seja a do JSON que voltou. */
    private fun StringBuilder.escrever(v: Any?) {
        when (v) {
            is JSONObject -> {
                append('{')
                v.keys().asSequence().sorted().forEach {
                    escrever(it)
                    escrever(v.opt(it))
                }
                append('}')
            }
            is JSONArray -> {
                append('[')
                for (i in 0 until v.length()) escrever(v.opt(i))
                append(']')
            }
            else -> {
                val s = v.toString()
                append(s.length).append(':').append(s)
            }
        }
    }

    /** Todo texto que há no que a casa devolveu. */
    fun textos(v: Any?): List<String> = when (v) {
        is JSONObject -> v.keys().asSequence().filter { it != "description" }.flatMap { textos(v.opt(it)) }.toList()
        is JSONArray -> (0 until v.length()).flatMap { textos(v.opt(it)) }
        is String -> listOf(v)
        else -> emptyList()
    }
}

class Envio(val fala: String, val feito: Boolean)

/** "Enviar pro HA" e o desfazer. Só se chama depois do sim da pessoa. */
class EnviarScript(
    private val filtro: FiltroTrancas,
    private val prazo: Long = 10_000,
    private val espera: Long = 1_500,
) {
    private class Resposta(val codigo: Int, val corpo: JSONObject?)

    /** Cria um script NOVO; nunca troca um que já existe. */
    suspend fun enviar(acesso: Acesso, plano: Plano): Envio = seguro("Não consegui criar no Home Assistant.") {
        // De novo, na hora de sair: o plano pode ter esperado o sim.
        if (filtro.citaTranca(plano.nome) || plano.passos.any(filtro::citaTranca)) return@seguro nao("Portão e fechadura não vão para a casa.")
        val endereco = "api/config/script/config/${plano.slug}"
        val antes = pedir(acesso, endereco)
        when (antes.codigo) {
            200 -> {
                val la = antes.corpo ?: return@seguro nao("A casa respondeu algo que não entendi. Nada mudou.")
                citou(la)
                return@seguro if (ScriptNaCasa.nosso(la) && ScriptNaCasa.assinatura(la) == ScriptNaCasa.assinatura(plano.corpo)) {
                    Envio("${plano.nome} já está no Home Assistant, igual.", true)
                } else if (ScriptNaCasa.nosso(la)) {
                    nao("Já há no Home Assistant uma versão anterior de ${plano.nome}. Desfaça o envio antes de mandar de novo.")
                } else {
                    nao("Já existe um script com esse nome no Home Assistant. Não mexi nele.")
                }
            }
            401, 403 -> return@seguro nao(SEM_ADMIN)
            404 -> Unit
            else -> return@seguro nao("Não consegui conferir se já existe. Nada foi criado.")
        }
        // Um script escrito à mão em outro arquivo não aparece na consulta acima.
        when (pedir(acesso, "api/states/script.${plano.slug}").codigo) {
            404 -> Unit
            200 -> return@seguro nao("Já existe um script com esse nome no Home Assistant. Não mexi nele.")
            else -> return@seguro nao("Não consegui conferir se já existe. Nada foi criado.")
        }
        val gravou = pedir(acesso, endereco) { post(CorpoUnico(plano.corpo)) }.codigo
        if (gravou == 401 || gravou == 403) return@seguro nao(SEM_ADMIN)
        val depois = pedir(acesso, endereco)
        val la = depois.corpo
        if (depois.codigo == 404) return@seguro nao("Não consegui criar no Home Assistant.")
        if (depois.codigo != 200 || la == null || citou(la) || !ScriptNaCasa.nosso(la) ||
            ScriptNaCasa.assinatura(la) != ScriptNaCasa.assinatura(plano.corpo)
        ) {
            return@seguro nao("Mandei o script, mas não consegui conferir. Olhe nos scripts do Home Assistant.")
        }
        var apareceu = false
        for (vez in 1..3) {
            apareceu = pedir(acesso, "api/states/script.${plano.slug}").codigo == 200
            if (apareceu) break
            delay(espera)
        }
        if (!apareceu) return@seguro Envio("Gravei ${plano.nome}, mas ele ainda não apareceu na casa. Confira no Home Assistant.", true)
        val fim = if (liberar(acesso, plano.slug)) "" else " Só falta liberar para a voz, em Assistentes de voz, Expor."
        Envio("${plano.nome} agora também é um script do Home Assistant.$fim", true)
    }

    /** Desfaz o envio: só retira o que saiu daqui e continua igual. */
    suspend fun retirar(acesso: Acesso, nome: String): Envio = seguro("Não consegui tirar do Home Assistant.") {
        val slug = ScriptNaCasa.slug(nome) ?: return@seguro nao("Não sei qual script tirar.")
        val endereco = "api/config/script/config/$slug"
        val antes = pedir(acesso, endereco)
        if (antes.codigo == 404) return@seguro nao("$nome não está no Home Assistant.")
        if (antes.codigo == 401 || antes.codigo == 403) return@seguro nao(SEM_ADMIN)
        val la = antes.corpo
        if (antes.codigo != 200 || la == null) return@seguro nao("Não consegui falar com o Home Assistant. Nada mudou.")
        citou(la)
        if (!ScriptNaCasa.nosso(la)) {
            return@seguro nao("Esse script não saiu daqui ou foi mudado no Home Assistant, então não mexi nele. Se quiser, apague por lá.")
        }
        pedir(acesso, endereco) { delete() }
        if (pedir(acesso, endereco).codigo == 404) {
            Envio("$nome saiu do Home Assistant e continua guardado no celular.", true)
        } else {
            nao("Pedi para tirar, mas não consegui confirmar. Confira no Home Assistant.")
        }
    }

    private fun nao(fala: String) = Envio(fala, false)

    /** O que a casa devolveu fala de tranca? Então um "sim" solto não vai para ela por um tempo. */
    private fun citou(config: JSONObject): Boolean {
        val sim = ScriptNaCasa.textos(config).any(filtro::falaCitaTranca)
        if (sim) filtro.casaFalouDeTranca()
        return sim
    }

    private suspend fun seguro(falha: String, fazer: suspend () -> Envio): Envio = withContext(Dispatchers.IO) {
        try {
            fazer()
        } catch (e: CancellationException) {
            throw e
        } catch (e: ErroCasa) {
            nao("$falha ${e.message}")
        } catch (_: Exception) {
            // Pode ter saído antes de falhar: não se afirma nada.
            nao("$falha Confira no Home Assistant antes de tentar de novo.")
        }
    }

    private suspend fun pedir(acesso: Acesso, caminho: String, como: Request.Builder.() -> Unit = {}): Resposta {
        val pedido = acesso.pedido(caminho).apply(como).build()
        return withTimeoutOrNull(prazo) {
            pedido.executar { r ->
                Resposta(r.code, if (r.code == 200) json(r.textoLimitado()) else null)
            }
        } ?: throw ErroCasa(ErroCasa.Tipo.DEMOROU)
    }

    /** Libera o script novo para a voz da casa; sem isso ele só não é chamado por lá. */
    private suspend fun liberar(acesso: Acesso, slug: String): Boolean = try {
        withTimeoutOrNull(prazo) {
            Canal.usar(acesso) {
                val dados = JSONObject().put("assistants", JSONArray().put("conversation"))
                    .put("entity_ids", JSONArray().put("script.$slug")).put("should_expose", true)
                resultado("homeassistant/expose_entity", dados) != null
            }
        } ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val SEM_ADMIN = "Essa chave do Home Assistant não é de administrador, então não posso mexer nos scripts de lá."
    }
}

/**
 * Por voz ou digitando: "envia o script cinema pro Home Assistant" e "tira o script cinema do Home Assistant". Mostra os
 * passos e só faz depois do sim. Vem antes de Scripts na lista de habilidades: "remove o script" é de lá.
 */
class EnviarScriptPorVoz(
    private val scripts: () -> List<Script>,
    private val acesso: () -> Acesso?,
    private val agente: () -> String,
    private val cliente: EnviarScript,
    private val filtro: FiltroTrancas,
    private val agora: () -> Long = { System.nanoTime() / 1_000_000 },
) : Habilidade {
    private class Espera(val conversa: Int, val ate: Long, val nome: String, val plano: Plano?)

    private var espera: Espera? = null

    override suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal? {
        val liso = RegrasScripts.plano(pedido.texto.trim())
        val e = espera.takeIf { continua && it != null && it.conversa == pedido.conversa && agora() <= it.ate }
        val envia = ENVIAR.find(liso)
        val tira = TIRAR.find(liso)
        if (pedido.bloqueado) return if (e != null || envia != null || tira != null) RespostaLocal.DESBLOQUEIE else null
        espera = null
        if (e != null) {
            if (SIM.matches(liso)) {
                val a = acesso() ?: return RespostaLocal(SEM_CASA)
                return RespostaLocal((if (e.plano != null) cliente.enviar(a, e.plano) else cliente.retirar(a, e.nome)).fala)
            }
            if (NAO.containsMatchIn(liso)) return RespostaLocal("Não mexi em nada na casa.")
        }
        val m = envia ?: tira ?: return null
        val dito = RegrasScripts.chave(m.groupValues[1])
        val script = scripts().firstOrNull { RegrasScripts.chave(it.nome) == dito }
        if (envia != null) {
            script ?: return RespostaLocal("Não tenho um script temporário chamado ${m.groupValues[1]}.")
            if (acesso() == null) return RespostaLocal(SEM_CASA)
            val idioma = pedido.idioma
            return when (val p = ScriptNaCasa.planejar(script, pedido.nome, idioma, agente(), filtro)) {
                is Planejado.Recusado -> RespostaLocal("Não levo ${script.nome}. ${p.motivo}")
                is Planejado.Pronto -> {
                    espera = Espera(pedido.conversa, agora() + VALE, script.nome, p.plano)
                    val passos = p.plano.passos.mapIndexed { i, x -> "${i + 1}, $x" }.joinToString("; ")
                    RespostaLocal("Vou criar no Home Assistant o script ${script.nome}, com estes passos: $passos. Posso?", espera = true)
                }
            }
        }
        // Apagado do celular, ainda dá para tirar da casa pelo nome.
        val nome = script?.nome ?: m.groupValues[1]
        if (filtro.citaTranca(nome)) return null
        espera = Espera(pedido.conversa, agora() + VALE, nome, null)
        return RespostaLocal("Tiro o script $nome do Home Assistant?", espera = true)
    }

    private companion object {
        const val VALE = 180_000L
        const val SEM_CASA = "O Home Assistant não está configurado, então nada foi feito."
        private const val SCRIPT = """(?:o |meu )?(?:e?scripts?|iscripts?|roteiros?)(?: temporario)?(?: chamado| do| da| de)? (.+?)"""
        private const val CASA = """(?:home ?assistant|home assistente|ha)\W*$"""
        val ENVIAR = Regex("""^\W*(?:envi\w+|mand\w+|adicion\w+|coloc\w+|salv\w+|lev\w+|cri\w+)\s+$SCRIPT\s+(?:pro|para o|pra|no|ao) $CASA""")
        val TIRAR = Regex("""^\W*(?:tir\w+|remov\w+|apag\w+|exclu\w+|desfaz\w*(?: o envio d[eo])?)\s+$SCRIPT\s+d[oe] $CASA""")
        val SIM = Regex("""^\W*(?:(?:sim|pode|isso|confirm\w+|ok|certo|claro|quero|manda\w*|envia\w*|tira\w*)\b[\s,.!]*)+(?:mesmo|por favor)?\W*$""")
        val NAO = Regex("""^\W*(?:nao|errado|cancel\w*|desist\w*|esquece|deixa (?:pra|para) la)\b""")
    }
}
