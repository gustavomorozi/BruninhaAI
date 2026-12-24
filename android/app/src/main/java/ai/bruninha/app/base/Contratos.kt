package ai.bruninha.app.base

import kotlinx.coroutines.flow.StateFlow

/** [escrita] aparece na tela; a voz lê [fala] no lugar. */
data class Pronuncia(val escrita: String, val fala: String, val ativa: Boolean = true)

/** Preferências sem segredo nenhum. As chaves ficam só no [Cofre]. */
data class Ajustes(
    val primeiroUsoFeito: Boolean = false,
    val nome: String = "Bruninha",
    /** #rrggbb */
    val cor: String = "#2f9bff",
    /** "pt-BR" ou "en-US" */
    val idioma: String = "pt-BR",
    /** [VozDisponivel.id]; vazio = a melhor voz feminina do celular. */
    val voz: String = "",
    val velocidade: Float = 1f,
    val falarRespostas: Boolean = true,
    /** Começa com poucos exemplos, que a pessoa pode desligar ou apagar. */
    val pronuncias: List<Pronuncia> = PRONUNCIAS_DE_FABRICA,
    /** Pede ao Android para transcrever sem internet, se ele souber. */
    val ouvirSemInternet: Boolean = false,
    /** Id em ia.Provedores; vazio = sem conversa por IA. */
    val provedor: String = "",
    val modelo: String = "",
    /** Só para o provedor "personalizado". */
    val enderecoIa: String = "",
    /** Já normalizado por rede.Enderecos; vazio = sem Home Assistant. */
    val haEndereco: String = "",
    /** entity_id do agente; vazio = o do assistente preferido no Home Assistant. */
    val haAgente: String = "",
    /** Satélite: a casa transcreve o que você fala (Assist), em vez do Android. */
    val ouvirPelaCasa: Boolean = false,
    /** Avisa a casa ao começar e ao terminar de ouvir (luzes ao conversar); exige chave de administrador. */
    val avisarCasa: Boolean = false,
    /** Botão flutuante sobre os outros aplicativos. */
    val bolha: Boolean = false,
    /** "calorosa", "direta" ou "divertida". */
    val personalidade: String = "calorosa",
    /** Para a previsão do tempo; vazio = ela pergunta. */
    val cidade: String = "",
    /** Depois de responder a um pedido falado, por quantos segundos ouve de novo sem toque; 0 = não ouve. */
    val seguirS: Int = 8,
    /** O mesmo, quando a resposta dela termina em pergunta; 0 = não ouve. */
    val respostaS: Int = 12,
    /** Falar o nome enquanto ela responde a interrompe. Só com [porNome]. */
    val interromper: Boolean = true,
    /** Um toque curto quando o pedido vem junto com o nome: ela entendeu que é com ela. */
    val somNome: Boolean = true,
    /** Como no PC: quem conversa é o assistente da casa, com os modelos dele; o provedor de IA fica de reserva. */
    val conversaPelaCasa: Boolean = false,
    /** A frase completa do portão, com a palavra-chave, vai à casa; ver PassePortao. Todo o resto continua barrado. */
    val portaoComSenha: Boolean = false,
    /** Depois de um comando cumprido ela não fica ouvindo, e a tela da chamada se fecha. */
    val fecharRapido: Boolean = true,
    /** Ponto verde ou vermelho ao lado da bateria: a escuta pelo nome está de pé ou não. */
    val pontoEscuta: Boolean = false,
    /** Com a voz da casa: o "Luz ligada." sai na voz do celular, sem esperar a casa gerar o áudio. */
    val confirmaRapida: Boolean = true,
    /** Quanto do que está atrás ainda se vê, em %, quando a tela escurece para ela aparecer. */
    val fundoChamada: Int = 25,
    /** Id em ia.Provedores usado se o principal falhar; vazio = nenhum. */
    val reserva: String = "",
    val reservaModelo: String = "",
    /** Fica ouvindo à espera do nome. */
    val porNome: Boolean = false,
    /** Outros jeitos de chamar, separados por vírgula. */
    val apelidos: String = "",
    /** 1 (só com certeza) a 5 (atende fácil). */
    val sensibilidade: Int = 3,
    /** Com a tela bloqueada, atende a casa e a conversa. Mexer no celular sempre pede o desbloqueio. */
    val casaBloqueada: Boolean = true,
    /** Só atende a voz cadastrada, quando chamada pelo nome. */
    val soDono: Boolean = false,
    /** A rede aparece por cima de outros aplicativos enquanto a assistente trabalha. */
    val redeFlutuante: Boolean = true,
    /** Do cartão por cima de outros aplicativos: 0 (sólido) a 60%. */
    val transparencia: Int = 10,
    /** Permite o Modo Visão: uma foto da câmera vai ao provedor de IA a cada pergunta. */
    val visao: Boolean = false,
    /** Vazio = automático. */
    val visaoModelo: String = "",
    /** entity_id dos agentes que tentam quando o principal não entende, separados por vírgula. */
    val haReservas: String = "",
    /** Deixa ir para serviços grátis de IA o que é pessoal (o texto copiado, por exemplo). */
    val privadoGratis: Boolean = false,
    /** Limites da IA por dia: -1 = o padrão, 0 = sem limite. */
    val iaPedidosDia: Int = -1,
    val iaLetrasDia: Int = -1,
    val iaSegundos: Int = 90,
    val iaLetrasResposta: Int = 2000,
    /** Pasta (content://) ou link das notas que ela consulta. */
    val skillsFonte: String = "",
    /** Um nome por linha. */
    val skillsLigadas: String = "",
    /** Idioma em que ela responde na conversa; vazio = o mesmo da escuta. */
    val idiomaResposta: String = "",
    /** Eventos disparados na casa quando [avisarCasa]. */
    val eventoOuvindo: String = "assistant_listening",
    val eventoFim: String = "assistant_done",
    /** Acende a tela quando chamada pelo nome. */
    val acenderTela: Boolean = false,
)

private val PRONUNCIAS_DE_FABRICA = listOf(
    Pronuncia("Claude", "Clód"),
    Pronuncia("Gemini", "Gêmini"),
    Pronuncia("Home Assistant", "Home Assístant"),
)

interface GuardaAjustes {
    val ajustes: StateFlow<Ajustes>
    fun mudar(como: (Ajustes) -> Ajustes)
}

/**
 * Segredos cifrados no aparelho. Cada um fica preso ao [destino] (esquema://host:porta) para o
 * qual foi salvo: pedir com outro destino devolve null, então trocar o endereço nunca manda a
 * chave antiga ao lugar novo.
 */
interface Cofre {
    fun guardar(nome: String, destino: String, valor: String)
    fun ler(nome: String, destino: String): String?
    fun tem(nome: String, destino: String): Boolean = ler(nome, destino) != null
    fun apagar(nome: String)
    fun apagarTudo()
}

object Segredos {
    const val CASA = "casa"
    fun ia(provedor: String) = "ia.$provedor"
}

// -- casa ---------------------------------------------------------------------

data class Acesso(val endereco: String, val token: String) {
    override fun toString() = "Acesso(oculto)" // nunca aparece em log nem em erro
}

data class Agente(val id: String, val nome: String)

sealed interface TesteCasa {
    /** [preferido]: agente do assistente preferido. [trancas]: quantos portões/fechaduras a casa tem. */
    data class Ok(val versao: String, val agentes: List<Agente>, val preferido: String, val trancas: Int) : TesteCasa
    data class Falhou(val motivo: String) : TesteCasa
}

sealed interface RespostaCasa {
    /**
     * [confirmado]: o próprio Home Assistant informou o que mudou (ou era só uma pergunta).
     * false = um agente DISSE que fez, sem nada que comprove; a tela avisa.
     */
    data class Respondeu(val fala: String, val confirmado: Boolean) : RespostaCasa
    /** A casa recebeu e não reconheceu: nada foi feito. */
    data object NaoEntendeu : RespostaCasa
    /** Nem chegou a conectar: nada foi feito. */
    data object NaoConectou : RespostaCasa
    /** 401/403: nada foi feito. */
    data object ChaveRecusada : RespostaCasa
    /** O pedido pode ter chegado, mas não houve resposta válida: não dá para saber. */
    data object SemConfirmacao : RespostaCasa
    /** Trava de portões e fechaduras: nada foi enviado. */
    data object Bloqueado : RespostaCasa
}

interface Casa {
    suspend fun testar(acesso: Acesso): TesteCasa

    /** Só as frases prontas do Home Assistant, sem modelo de IA. */
    suspend fun fraseFixa(acesso: Acesso, texto: String, idioma: String): RespostaCasa

    /** Frases prontas primeiro; se não reconhecer, [agente] ("" = o preferido da casa). */
    suspend fun pedir(acesso: Acesso, texto: String, idioma: String, agente: String): RespostaCasa

    /**
     * O pedido do portão com a palavra-chave: vai uma vez, só às frases prontas da casa. Nunca a um agente de IA nem a
     * um reserva. O que não é a frase completa é [RespostaCasa.Bloqueado].
     */
    suspend fun portao(acesso: Acesso, frase: String, idioma: String): RespostaCasa

    fun esquecerConversa()

    /**
     * Modo satélite, ouvir: manda áudio PCM 16 kHz mono 16 bits ao Assist e recebe SÓ a transcrição
     * (a casa não age: o texto ainda passa pela trava daqui). [audio] termina quando a pessoa para;
     * a casa também pode encerrar ao perceber silêncio. "" = não ouviu nada.
     * @throws FalhaCasa
     */
    suspend fun transcrever(acesso: Acesso, idioma: String, audio: kotlinx.coroutines.flow.Flow<ByteArray>): String

    /** As vozes que a casa oferece no idioma; os ids começam com [VOZ_DA_CASA]. @throws FalhaCasa */
    suspend fun vozes(acesso: Acesso, idioma: String): List<VozDisponivel>

    /** Modo satélite, falar: o áudio (mp3/wav). [voz]: um id de [vozes] ou "" = a do assistente preferido. @throws FalhaCasa */
    suspend fun sintetizar(acesso: Acesso, texto: String, idioma: String, voz: String = ""): ByteArray

    /** Eventos assistant_listening / assistant_done. Nunca levanta erro. */
    suspend fun avisarEscuta(acesso: Acesso, ouvindo: Boolean, letras: Int)
}

/** [mensagem] é em português e pode ser mostrada; sem chave nem endereço. */
class FalhaCasa(mensagem: String) : Exception(mensagem)

// -- habilidades do próprio celular --------------------------------------------

/**
 * [texto] já passou pela trava de portões. [conversa] muda quando a pessoa limpa a tela.
 * [bloqueado]: a tela está bloqueada. O que mexe no celular ou mostra algo pessoal responde [RespostaLocal.DESBLOQUEIE], sem fazer nada.
 */
data class PedidoLocal(val texto: String, val nome: String, val idioma: String, val porVoz: Boolean, val conversa: Int, val bloqueado: Boolean = false)

/** [espera]: a próxima fala vai primeiro para a mesma habilidade ("Para quando?"). */
data class RespostaLocal(val fala: String, val espera: Boolean = false, val precisaDesbloquear: Boolean = false) {
    companion object {
        val DESBLOQUEIE = RespostaLocal("Para isso, desbloqueie o celular.", precisaDesbloquear = true)
    }
}

/**
 * Algo que o celular resolve sozinho, sem IA nem casa (lembrete, previsão do tempo, abrir um app).
 * Só diz que fez depois que o Android confirmou. Nunca aciona portão, porta nem fechadura.
 */
interface Habilidade {
    /** null = não é comigo. Rápido e sem rede quando não for. [continua]: a resposta anterior pediu [RespostaLocal.espera]. */
    suspend fun tentar(pedido: PedidoLocal, continua: Boolean): RespostaLocal?
    /** Fatos que a conversa por IA pode usar ("mora em Recife"). */
    fun fatos(): List<String> = emptyList()
}

// -- IA -----------------------------------------------------------------------

data class Fala(val daPessoa: Boolean, val texto: String)

data class AcessoIa(val provedor: String, val endereco: String, val modelo: String, val chave: String) {
    override fun toString() = "AcessoIa(oculto)"
}

/** [mensagem] é em português e pode ser mostrada; nunca contém chave nem corpo de resposta. */
class FalhaIa(mensagem: String) : Exception(mensagem)

interface Inteligencia {
    /** Ids dos modelos de conversa, lidos do provedor. @throws FalhaIa */
    suspend fun modelos(acesso: AcessoIa): List<String>

    /** Resposta limpa, pronta para ler em voz alta. @throws FalhaIa */
    suspend fun conversar(acesso: AcessoIa, instrucoes: String, conversa: List<Fala>): String
}

// -- voz ----------------------------------------------------------------------

sealed interface Escuta {
    data class Nivel(val valor: Float) : Escuta // 0..1
    data class Parcial(val texto: String) : Escuta
    /** Alguém começou a falar. */
    data object Comecou : Escuta
    data class Final(val texto: String) : Escuta // "" = não ouviu nada
    data class Erro(val mensagem: String) : Escuta
}

/** Sempre na thread principal. Uma escuta por vez. */
interface Ouvido {
    fun disponivel(): Boolean
    /** Emite Nivel, Comecou e Parcial e termina com um único Final ou Erro. */
    fun ouvir(idioma: String, semInternet: Boolean, ao: (Escuta) -> Unit)
    /** Para de gravar e entrega o que ouviu (Final). */
    fun terminar()
    /** Desiste: nenhum evento depois disto. */
    fun cancelar()
}

/** Começo do id das vozes que o Home Assistant gera: "casa|motor|língua|voz". Sozinho = a do assistente preferido. */
const val VOZ_DA_CASA = "casa|"

enum class Genero(val nome: String) { FEMININA("Feminina"), MASCULINA("Masculina"), DESCONHECIDO("") }

/** [origem]: quem gera a voz, em palavras para a tela. */
data class VozDisponivel(
    val id: String,
    val nome: String,
    val genero: Genero,
    val origem: String,
    val precisaInternet: Boolean = false,
)

interface Voz {
    /** Vozes do idioma, femininas conhecidas primeiro. */
    suspend fun vozes(idioma: String): List<VozDisponivel>
    /** Suspende até terminar de falar. false = não conseguiu. Cancelar a coroutine cala na hora. */
    suspend fun falar(texto: String, idioma: String, voz: String, velocidade: Float): Boolean
    /** A última fala saiu por outra voz, porque a casa não respondeu. */
    val usouReserva: Boolean get() = false
    /** Volume do que está sendo falado, de 0 a 1; 0 = não dá para medir. */
    val nivel: Float get() = 0f
    fun calar()
    fun fechar()
}
