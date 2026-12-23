package ai.bruninha.app.ui

import androidx.compose.foundation.background
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// -- contas puras, com a cor em 0xAARRGGBB -------------------------------------

const val FUNDO = 0xFF05080D.toInt()
private const val PRETO = 0xFF000000.toInt()
private const val BRANCO = 0xFFFFFFFF.toInt()
const val COR_PADRAO = "#2f9bff"

val CORES = listOf(
    "Azul" to COR_PADRAO,
    "Rosa" to "#ff5fb0",
    "Roxo" to "#a46bff",
    "Verde" to "#2fd574",
    "Laranja" to "#ff8a1f",
    "Vermelho" to "#ff4d5e",
)

private fun canal(cor: Int, desloca: Int) = (cor shr desloca) and 0xff

/** Mistura duas cores; [t] = quanto da segunda. */
fun misturar(a: Int, b: Int, t: Float): Int {
    fun c(d: Int) = (canal(a, d) + (canal(b, d) - canal(a, d)) * t).roundToInt().coerceIn(0, 255) shl d
    return PRETO or c(16) or c(8) or c(0)
}

private fun luz(cor: Int): Double {
    fun c(d: Int): Double {
        val v = canal(cor, d) / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * c(16) + 0.7152 * c(8) + 0.0722 * c(0)
}

/** Contraste WCAG, de 1 a 21. */
fun contraste(a: Int, b: Int): Double {
    val x = luz(a)
    val y = luz(b)
    return (max(x, y) + 0.05) / (min(x, y) + 0.05)
}

/** Preto ou branco, o que se lê melhor sobre [fundo]. */
fun sobre(fundo: Int): Int = if (contraste(fundo, PRETO) >= contraste(fundo, BRANCO)) PRETO else BRANCO

/** Clareia ou escurece a cor até ela se ler (AA, 4,5:1) sobre [fundo]. */
fun legivel(cor: Int, fundo: Int): Int {
    val alvo = sobre(fundo)
    for (passo in 0..20) {
        val nova = misturar(cor, alvo, passo / 20f)
        if (contraste(nova, fundo) >= 4.5) return nova
    }
    return alvo
}

/** "#rrggbb" -> cor. Qualquer outra coisa é o azul padrão. */
fun corDoHex(texto: String): Int {
    val certo = texto.takeIf { Regex("#[0-9a-fA-F]{6}").matches(it) } ?: COR_PADRAO
    return PRETO or certo.drop(1).toInt(16)
}

fun hexDaCor(cor: Int): String = "#" + (cor and 0xffffff).toString(16).padStart(6, '0')

/** Matiz em graus, 0 a 360. */
fun matiz(cor: Int): Float {
    val r = canal(cor, 16)
    val g = canal(cor, 8)
    val b = canal(cor, 0)
    val maior = maxOf(r, g, b)
    val d = (maior - minOf(r, g, b)).toFloat()
    if (d == 0f) return 0f
    val h = when (maior) {
        r -> (g - b) / d
        g -> (b - r) / d + 2
        else -> (r - g) / d + 4
    }
    return (h * 60 + 360) % 360
}

// -- tema -----------------------------------------------------------------------

/** Tudo sai de uma cor só. [acento] sempre se lê sobre [painel] e [realce]. */
@Immutable
class Paleta(cor: Color) {
    private val c = cor.toArgb()
    private val a = legivel(c, misturar(FUNDO, c, 0.2f))
    val cor = Color(c)
    val sobreCor = Color(sobre(c))
    val acento = Color(a)
    val painel = Color(misturar(FUNDO, c, 0.06f))
    val realce = Color(misturar(FUNDO, c, 0.2f))
    val linha = Color(misturar(FUNDO, a, 0.3f))
    val borda = Color(misturar(FUNDO, a, 0.72f))
    val texto = Color(0xFFF1F6FA)
    val fraco = Color(0xFFA9B6C2)
    val alerta = Color(0xFFFFC36B)
    val erro = Color(0xFFFF9AA5)
    val perigo = Color(0xFFC62839)
}

val LocalPaleta = staticCompositionLocalOf { Paleta(Color(corDoHex(COR_PADRAO))) }

object Letra {
    val corpo = TextStyle(fontSize = 16.sp, lineHeight = 23.sp)
    val pequena = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val rotulo = TextStyle(
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.16.em,
    )
    val titulo = TextStyle(
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp, lineHeight = 27.sp, letterSpacing = 0.04.em,
    )
}

@Composable
fun TemaBruninha(cor: String, conteudo: @Composable () -> Unit) {
    val p = remember(cor) { Paleta(Color(corDoHex(cor))) }
    val esquema = remember(p) {
        darkColorScheme(
            primary = p.acento, onPrimary = p.sobreCor, background = Color(FUNDO), onBackground = p.texto,
            surface = p.painel, onSurface = p.texto, surfaceVariant = p.realce, onSurfaceVariant = p.fraco,
            outline = p.borda, error = p.erro,
        )
    }
    MaterialTheme(colorScheme = esquema) {
        CompositionLocalProvider(
            LocalPaleta provides p,
            LocalContentColor provides p.texto,
            LocalTextStyle provides Letra.corpo,
            content = conteudo,
        )
    }
}

/** Quase preto, com um sopro da cor no alto. */
fun Modifier.fundo(p: Paleta): Modifier =
    background(Color(FUNDO)).background(Brush.verticalGradient(listOf(p.cor.copy(alpha = 0.09f), Color.Transparent)))
