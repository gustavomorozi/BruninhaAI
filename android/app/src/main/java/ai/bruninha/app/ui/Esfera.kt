package ai.bruninha.app.ui

import ai.bruninha.app.nucleo.Fase
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Nós na casca e no miolo, cada um ligado aos vizinhos mais próximos. Montada uma vez. */
class Malha(casca: Int, miolo: Int, ligacoes: Int, val brilho: Boolean) {
    val total = casca + miolo
    val pontos = FloatArray(total * 3)
    val semente = FloatArray(total)
    /** Pares de nós. */
    val fios: IntArray
    val vizinhos: Array<IntArray>

    init {
        var s = 7L
        fun sorteio(): Float {
            s = s * 16807 % 2147483647
            return (s / 2147483647.0).toFloat()
        }
        val ouro = PI * (3 - sqrt(5.0))
        for (i in 0 until total) {
            val y: Float
            val a: Double
            val r: Float
            if (i < casca) {
                y = 1 - i / (casca - 1f) * 2
                a = ouro * i
                r = 0.72f + sorteio() * 0.32f
            } else {
                y = sorteio() * 2 - 1
                a = sorteio() * 2 * PI
                r = 0.08f + sorteio().pow(0.7f) * 0.6f
            }
            val anel = sqrt(max(0f, 1 - y * y))
            pontos[i * 3] = cos(a).toFloat() * anel * r
            pontos[i * 3 + 1] = y * r
            pontos[i * 3 + 2] = sin(a).toFloat() * anel * r
            semente[i] = sorteio() * 2 * PI.toFloat()
        }
        val vistos = LinkedHashSet<Int>()
        val dist = FloatArray(ligacoes + 1)
        val quem = IntArray(ligacoes + 1)
        for (i in 0 until total) {
            val quantos = if (i < casca) ligacoes else ligacoes + 1
            dist.fill(Float.MAX_VALUE)
            for (j in 0 until total) {
                if (j == i) continue
                val x = pontos[i * 3] - pontos[j * 3]
                val y = pontos[i * 3 + 1] - pontos[j * 3 + 1]
                val z = pontos[i * 3 + 2] - pontos[j * 3 + 2]
                val d = x * x + y * y + z * z
                if (d >= dist[quantos - 1]) continue
                var k = quantos - 1
                while (k > 0 && dist[k - 1] > d) {
                    dist[k] = dist[k - 1]
                    quem[k] = quem[k - 1]
                    k--
                }
                dist[k] = d
                quem[k] = j
            }
            for (k in 0 until quantos) vistos += min(i, quem[k]) * total + max(i, quem[k])
        }
        fios = IntArray(vistos.size * 2)
        val v = Array(total) { ArrayList<Int>() }
        vistos.forEachIndexed { n, par ->
            val a = par / total
            val b = par % total
            fios[n * 2] = a
            fios[n * 2 + 1] = b
            v[a] += b
            v[b] += a
        }
        vizinhos = Array(total) { v[it].toIntArray() }
    }

    companion object {
        val cheia by lazy { Malha(700, 220, 3, brilho = true) }
        /** Para o tamanho pequeno e aparelho com pouca memória. */
        val leve by lazy { Malha(270, 60, 3, brilho = false) }
    }
}

/** Uma corrente que corre de um neurônio a outro e, ao chegar, se ramifica. */
class Impulso(val a: Int, val b: Int, val geracao: Int, val passo: Float) {
    var u = 0f
}

/** O movimento da esfera, igual ao do programa do PC (neuralSphere.ts). Vetores reaproveitados a cada quadro. */
class Esfera(val malha: Malha) {
    private val sorte = Random(7)
    val tela = FloatArray(malha.total * 3)
    /** Por profundidade: longe, meio e perto. Cada fio são [PARTES] retas, para ficar curvo. */
    val linhas = Array(3) { FloatArray(malha.fios.size / 2 * PARTES * 4) }
    val usados = IntArray(3)
    val faiscas = FloatArray((if (malha.brilho) 90 else 45) * 3)
    var impulsos = ArrayList<Impulso>()
        private set
    val clarao = FloatArray(malha.total)
    var tempo = 20_000f
        private set
    var voz = 0f
        private set
    var cx = 0f
        private set
    var cy = 0f
        private set
    var raio = 0f
        private set
    private var empurrao = 0f
    private var fase: Fase? = null

    fun disparar(quantos: Int, geracao: Int) {
        if (quantos >= 8) empurrao = min(0.3f, empurrao + 0.14f)
        repeat(quantos) {
            if (impulsos.size >= 500) return
            val a = sorte.nextInt(malha.total)
            val v = malha.vizinhos[a]
            if (v.isNotEmpty()) impulsos += Impulso(a, v[sorte.nextInt(v.size)], geracao, 0.035f + sorte.nextFloat() * 0.03f)
        }
    }

    /** [dt] em segundos. */
    fun andar(dt: Float, agora: Fase, nivel: Float) {
        val quadros = dt * 60
        tempo += dt * 1000
        // A voz do aparelho não informa volume: ao falar, um balanço faz as vezes dele.
        val alvo = when (agora) {
            Fase.FALANDO -> if (nivel > 0f) nivel else 0.35f + 0.25f * sin(tempo / 90) * sin(tempo / 233)
            Fase.OUVINDO -> nivel
            else -> 0f
        }.coerceIn(0f, 1f)
        voz += (alvo - voz) * (1 - 0.75f.pow(quadros))
        empurrao *= 0.965f.pow(quadros)
        if (agora != fase) {
            disparar(
                when {
                    fase == Fase.ESPERA -> 24 // acabou de ser chamada
                    agora == Fase.PENSANDO -> 14
                    agora == Fase.ESPERA -> 2
                    else -> 8
                },
                6,
            )
            fase = agora
        }
        val chance = when (agora) {
            Fase.PENSANDO -> 0.45f
            Fase.ESPERA -> 0.012f
            else -> 0.03f + voz * 0.9f
        }
        if (sorte.nextFloat() < chance * quadros) disparar(1 + (voz * 3).toInt(), 4)

        val sobra = ArrayList<Impulso>(impulsos.size + 8)
        for (m in impulsos) {
            m.u += m.passo * (1 + voz) * quadros
            if (m.u < 1) {
                sobra += m
                continue
            }
            clarao[m.b] = 1f
            if (m.geracao == 0) continue
            val v = malha.vizinhos[m.b]
            repeat(if (sorte.nextFloat() < 0.45f) 2 else 1) {
                val c = v[sorte.nextInt(v.size)]
                if (c != m.a && sobra.size < 500) sobra += Impulso(m.b, c, m.geracao - 1, m.passo)
            }
        }
        impulsos = sobra
        val apaga = 0.9f.pow(quadros)
        for (i in clarao.indices) if (clarao[i] > 0f) clarao[i] = if (clarao[i] < 0.02f) 0f else clarao[i] * apaga
    }

    fun projetar(centroX: Float, centroY: Float, base: Float) {
        val p = malha.pontos
        val s = malha.semente
        val t = tempo
        raio = base * (1 + 0.13f * sin(t * 0.00033f) + 0.05f * sin(t * 0.00011f + 1) + empurrao)
        cx = centroX + raio * 0.05f * sin(t * 0.00021f)
        cy = centroY + raio * 0.04f * sin(t * 0.00017f + 2)
        val gira = t * 0.00016f + voz * 0.4f
        val inclina = 0.35f + sin(t * 0.00007f) * 0.25f
        val ci = cos(inclina)
        val si = sin(inclina)
        for (i in 0 until malha.total) {
            val x = p[i * 3]
            val y = p[i * 3 + 1]
            val z = p[i * 3 + 2]
            val k = 1 + 0.2f * sin(x * 5.2f + t * 0.0007f) * cos(y * 4.1f - t * 0.00055f) +
                0.13f * sin(z * 6.3f + y * 2 + t * 0.0009f) + 0.04f * sin(t * 0.0013f + s[i]) +
                voz * (0.1f + 0.16f * sin(t * 0.011f + s[i] * 3))
            // Cada faixa de altura gira no seu ritmo, e a massa se mexe como um líquido.
            val g = gira + 0.7f * sin(t * 0.00031f + y * 2.4f)
            val cg = cos(g)
            val sg = sin(g)
            val x1 = (x * cg + z * sg) * k
            val z1 = (z * cg - x * sg) * k
            val y2 = y * k * ci - z1 * si
            val z2 = y * k * si + z1 * ci
            val perto = 3.2f / (3.2f - z2)
            tela[i * 3] = cx + x1 * raio * perto
            tela[i * 3 + 1] = cy + y2 * raio * perto
            tela[i * 3 + 2] = z2
        }
        usados.fill(0)
        val fios = malha.fios
        var e = 0
        while (e < fios.size) {
            val a = fios[e] * 3
            val b = fios[e + 1] * 3
            val z = (tela[a + 2] + tela[b + 2]) / 2
            val camada = if (z < -0.33f) 0 else if (z < 0.33f) 1 else 2
            val l = linhas[camada]
            var n = usados[camada]
            val curva = 0.32f * sin(s[fios[e]] * 5 + s[fios[e + 1]] + t * 0.0006f)
            val x0 = tela[a]
            val y0 = tela[a + 1]
            val x1 = tela[b]
            val y1 = tela[b + 1]
            val mx = (x0 + x1) / 2 - (y1 - y0) * curva
            val my = (y0 + y1) / 2 + (x1 - x0) * curva
            var px = x0
            var py = y0
            for (parte in 1..PARTES) {
                val u = parte / PARTES.toFloat()
                val w = 1 - u
                val qx = w * w * x0 + 2 * w * u * mx + u * u * x1
                val qy = w * w * y0 + 2 * w * u * my + u * u * y1
                l[n++] = px
                l[n++] = py
                l[n++] = qx
                l[n++] = qy
                px = qx
                py = qy
            }
            usados[camada] = n
            e += 2
        }
        val ritmo = 0.0004f + voz * 0.0025f
        val pares = fios.size / 2
        for (i in 0 until faiscas.size / 3) {
            val f = (i * 7919 % pares) * 2
            val a = fios[f] * 3
            val b = fios[f + 1] * 3
            val u = (i * 0.6180339f + t * ritmo) % 1f
            faiscas[i * 3] = tela[a] + (tela[b] - tela[a]) * u
            faiscas[i * 3 + 1] = tela[a + 1] + (tela[b + 1] - tela[a + 1]) * u
            faiscas[i * 3 + 2] = tela[a + 2]
        }
    }

    companion object {
        const val PARTES = 4
    }
}
