package ai.bruninha.app.ia

import ai.bruninha.app.base.AcessoIa
import ai.bruninha.app.base.Fala
import ai.bruninha.app.base.FalhaIa
import ai.bruninha.app.base.Inteligencia
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

/** Pedidos e letras enviadas e recebidas num dia. */
data class Uso(val dia: String = "", val pedidos: Int = 0, val letras: Long = 0)

/** Os limites da pessoa. Nos diários, -1 = o padrão do tipo de serviço e 0 = sem limite. */
data class ConfigLimites(
    val pedidosDia: Int = -1,
    val letrasDia: Int = -1,
    /** Tempo máximo de uma resposta. O OkHttp corta em 90 de qualquer jeito. */
    val segundos: Int = 90,
    /** Tamanho máximo de uma resposta. A limpeza corta em 2000 de qualquer jeito. */
    val letrasResposta: Int = 2000,
)

data class Teto(val pedidos: Int, val letras: Long)

object Limites {
    /** Os mesmos do PC (model_guard.py). Serviço na rede própria não conta. */
    fun teto(destino: Destino, c: ConfigLimites): Teto {
        if (destino == Destino.LOCAL) return Teto(0, 0)
        val gratis = destino == Destino.GRATIS
        return Teto(
            if (c.pedidosDia >= 0) c.pedidosDia else if (gratis) 1500 else 3000,
            if (c.letrasDia >= 0) c.letrasDia.toLong() else if (gratis) 20_000_000L else 40_000_000L,
        )
    }

    fun cortar(texto: String, maximo: Int): String {
        if (texto.length <= maximo) return texto
        val parte = texto.take(maximo)
        val fim = parte.indexOfLast { it in ".!?…" }
        if (fim > maximo / 3) return parte.substring(0, fim + 1)
        return parte.substringBeforeLast(' ').trimEnd() + "..."
    }
}

interface GuardaUso {
    fun ler(provedor: String): Uso?
    fun gravar(provedor: String, uso: Uso)
}

class Contador(private val guarda: GuardaUso, private val hoje: () -> LocalDate = { LocalDate.now() }) {
    /** O de hoje; virou o dia, começa do zero. */
    @Synchronized
    fun uso(provedor: String): Uso {
        val dia = hoje().toString()
        return guarda.ler(provedor)?.takeIf { it.dia == dia } ?: Uso(dia)
    }

    /** Conta o pedido antes de sair. false = passaria do limite, e nada é contado. */
    @Synchronized
    fun reservar(provedor: String, letras: Int, teto: Teto): Boolean {
        val u = uso(provedor)
        if ((teto.pedidos > 0 && u.pedidos >= teto.pedidos) || (teto.letras > 0 && u.letras + letras > teto.letras)) return false
        guarda.gravar(provedor, u.copy(pedidos = u.pedidos + 1, letras = u.letras + letras))
        return true
    }

    @Synchronized
    fun somar(provedor: String, letras: Int) {
        val u = uso(provedor)
        guarda.gravar(provedor, u.copy(letras = u.letras + letras))
    }
}

/**
 * Envolve o cliente de IA: tira os segredos do que sai para fora da rede, respeita os limites do dia e corta a resposta
 * demorada ou grande demais. A reserva passa por aqui também, com a conta dela.
 */
class IaComLimites(
    private val dentro: Inteligencia,
    private val contador: Contador,
    private val config: () -> ConfigLimites,
    private val enderecoLocal: (String) -> Boolean,
    private val meusSegredos: () -> List<String> = { emptyList() },
) : Inteligencia {
    override suspend fun modelos(acesso: AcessoIa): List<String> = dentro.modelos(acesso)

    override suspend fun conversar(acesso: AcessoIa, instrucoes: String, conversa: List<Fala>): String {
        val c = config()
        val destino = Privacidade.destino(acesso.provedor, acesso.modelo, enderecoLocal(acesso.endereco))
        var sistema = instrucoes
        var falas = conversa
        if (destino != Destino.LOCAL) {
            val meus = withContext(Dispatchers.IO) { meusSegredos() } + acesso.chave
            sistema = Privacidade.semSegredos(instrucoes, meus)
            falas = conversa.map { it.copy(texto = Privacidade.semSegredos(it.texto, meus)) }
            val tamanho = sistema.length + falas.sumOf { it.texto.length }
            if (!contador.reservar(acesso.provedor, tamanho, Limites.teto(destino, c))) {
                val nome = Provedores.de(acesso.provedor)?.nome ?: acesso.provedor
                throw FalhaIa("O limite de hoje de $nome acabou. Ele volta a valer à meia-noite.")
            }
        }
        val segundos = c.segundos.coerceIn(5, 90)
        val resposta = withTimeoutOrNull(segundos * 1000L) { dentro.conversar(acesso, sistema, falas) }
            ?: throw FalhaIa("O provedor de IA demorou demais para responder.")
        if (destino != Destino.LOCAL) contador.somar(acesso.provedor, resposta.length)
        return Limites.cortar(resposta, c.letrasResposta.coerceIn(200, 2000))
    }
}

/** A contagem fica só no aparelho. */
class GuardaUsoAndroid(contexto: Context) : GuardaUso {
    private val prefs = contexto.applicationContext.getSharedPreferences("uso_ia", Context.MODE_PRIVATE)

    override fun ler(provedor: String): Uso? {
        val p = prefs.getString(provedor, null)?.split('|') ?: return null
        if (p.size != 3) return null
        return Uso(p[0], p[1].toIntOrNull() ?: return null, p[2].toLongOrNull() ?: return null)
    }

    override fun gravar(provedor: String, uso: Uso) {
        prefs.edit().putString(provedor, "${uso.dia}|${uso.pedidos}|${uso.letras}").apply()
    }
}
