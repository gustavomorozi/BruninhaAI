package ai.bruninha.app.dados

import ai.bruninha.app.nucleo.Mensagem
import ai.bruninha.app.nucleo.Origem
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Onde a rede flutuante aparece. */
enum class LugarRede(val nome: String) { EM_CIMA("Em cima"), NO_MEIO("No meio"), EMBAIXO("Embaixo") }

/** [orbeDp]: o lado do orbe na janela flutuante. */
enum class TamanhoRede(val nome: String, val orbeDp: Int) { PEQUENA("Pequena", 88), MEDIA("Média", 132), GRANDE("Grande", 188) }

/** O que é só de tela: histórico, rede flutuante e tela acesa. Sem segredo nenhum. */
data class AjustesTela(
    val historico: Boolean = true,
    val maximo: Int = 100,
    val dias: Int = 7,
    val lugar: LugarRede = LugarRede.EMBAIXO,
    val tamanho: TamanhoRede = TamanhoRede.MEDIA,
    val telaAcesa: Boolean = true,
    /** Orbe com menos traços, para gastar menos bateria. */
    val leve: Boolean = false,
) {
    fun paraJson(): JSONObject = JSONObject().put("historico", historico).put("maximo", maximo).put("dias", dias)
        .put("lugar", lugar.name).put("tamanho", tamanho.name).put("telaAcesa", telaAcesa).put("leve", leve)

    companion object {
        val MAXIMOS = listOf(20, 50, 100, 200, 500)
        val DIAS = listOf(1, 7, 30, 90)

        /** Nunca falha: o que faltar ou não valer fica como em [base]. */
        fun de(o: JSONObject?, base: AjustesTela = AjustesTela()): AjustesTela {
            o ?: return base
            fun numero(campo: String, faixa: IntRange, senao: Int) = (o.opt(campo) as? Number)?.toInt()?.takeIf { it in faixa } ?: senao
            return AjustesTela(
                historico = o.opt("historico") as? Boolean ?: base.historico,
                maximo = numero("maximo", 10..500, base.maximo),
                dias = numero("dias", 1..90, base.dias),
                lugar = LugarRede.entries.firstOrNull { it.name == o.opt("lugar") } ?: base.lugar,
                tamanho = TamanhoRede.entries.firstOrNull { it.name == o.opt("tamanho") } ?: base.tamanho,
                telaAcesa = o.opt("telaAcesa") as? Boolean ?: base.telaAcesa,
                leve = o.opt("leve") as? Boolean ?: base.leve,
            )
        }
    }
}

/** Uma só para o app: quem muda e quem lê veem o mesmo valor. */
class GuardaTela private constructor(contexto: Context) {
    private val prefs = contexto.getSharedPreferences("tela", Context.MODE_PRIVATE)
    private val atual = MutableStateFlow(
        AjustesTela.de(runCatching { JSONObject(prefs.getString("json", null).orEmpty()) }.getOrNull()),
    )
    val ajustes: StateFlow<AjustesTela> = atual

    fun mudar(como: (AjustesTela) -> AjustesTela) {
        synchronized(atual) {
            val novo = AjustesTela.de(como(atual.value).paraJson())
            prefs.edit().putString("json", novo.paraJson().toString()).apply()
            atual.value = novo
        }
    }

    companion object {
        @Volatile private var unica: GuardaTela? = null

        fun de(contexto: Context): GuardaTela =
            unica ?: synchronized(this) { unica ?: GuardaTela(contexto.applicationContext).also { unica = it } }
    }
}

private class Guardada(val origem: Origem, val texto: String, val bloqueada: Boolean, val quando: Long)

/**
 * A conversa num arquivo privado do aplicativo (o backup já está desligado). Guarda no máximo [AjustesTela.maximo]
 * mensagens dos últimos [AjustesTela.dias] dias. A gravação sai da thread de quem chama, na ordem.
 */
class GuardaConversa(
    private val arquivo: File,
    private val opcoes: () -> AjustesTela,
    private val agora: () -> Long = System::currentTimeMillis,
    private val gravador: Executor = Executors.newSingleThreadExecutor(),
) {
    private var lista: MutableList<Guardada>? = null

    /** O que ainda vale, na ordem, com ids de 0 em diante. Lê o arquivo na primeira vez. */
    @Synchronized
    fun carregar(): List<Mensagem> {
        if (!opcoes().historico) {
            apagar()
            return emptyList()
        }
        return podar().mapIndexed { i, g -> Mensagem(i.toLong(), g.origem, g.texto, g.bloqueada) }
    }

    /** Chamar a cada mensagem nova. Desligado, não guarda nada. */
    @Synchronized
    fun registrar(m: Mensagem) {
        if (!opcoes().historico) return
        lidas().add(Guardada(m.origem, m.texto.take(LETRAS), m.bloqueada, agora()))
        gravar(podar())
    }

    /** Depois de mudar os limites, o que passou deles some já. */
    @Synchronized
    fun conferir() {
        if (opcoes().historico) gravar(podar()) else apagar()
    }

    @Synchronized
    fun apagar() {
        lista = mutableListOf()
        gravador.execute {
            arquivo.delete()
            provisorio().delete()
        }
    }

    private fun lidas(): MutableList<Guardada> = lista ?: ler().also { lista = it }

    private fun podar(): List<Guardada> {
        val o = opcoes()
        val l = lidas()
        val desde = agora() - o.dias * DIA
        l.removeAll { it.quando < desde }
        while (l.size > o.maximo) l.removeAt(0)
        return l
    }

    /** Arquivo estragado não derruba o app: o que não se entende fica de fora. */
    private fun ler(): MutableList<Guardada> {
        val saida = mutableListOf<Guardada>()
        val l = runCatching { JSONArray(arquivo.readText()) }.getOrNull() ?: return saida
        for (i in 0 until l.length()) {
            val o = l.optJSONObject(i) ?: continue
            val origem = Origem.entries.firstOrNull { it.name == o.opt("o") } ?: continue
            val texto = o.opt("t") as? String ?: continue
            val quando = (o.opt("q") as? Number)?.toLong() ?: continue
            // Sem a marca, vale como não feita com a tela bloqueada: não aparece sobre o bloqueio.
            saida += Guardada(origem, texto, o.opt("b") as? Boolean ?: false, quando)
        }
        return saida
    }

    private fun provisorio() = File(arquivo.path + ".novo")

    private fun gravar(itens: List<Guardada>) {
        val json = JSONArray().also { l ->
            itens.forEach { l.put(JSONObject().put("o", it.origem.name).put("t", it.texto).put("b", it.bloqueada).put("q", it.quando)) }
        }.toString()
        gravador.execute {
            // Escreve ao lado e troca: desligar o celular no meio não estraga o que já havia.
            runCatching {
                val novo = provisorio()
                novo.writeText(json)
                Files.move(novo.toPath(), arquivo.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }

    companion object {
        private const val DIA = 86_400_000L
        private const val LETRAS = 4000
        @Volatile private var unica: GuardaConversa? = null

        fun de(contexto: Context): GuardaConversa = unica ?: synchronized(this) {
            unica ?: contexto.applicationContext.let { c ->
                val tela = GuardaTela.de(c)
                GuardaConversa(File(c.filesDir, "conversa.json"), { tela.ajustes.value }).also { unica = it }
            }
        }
    }
}
