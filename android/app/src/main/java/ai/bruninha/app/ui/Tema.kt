package ai.bruninha.app.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.os.Build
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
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
    val linha = acento.copy(alpha = 0.28f)
    val borda = acento
    val texto = Color(misturar(0xFFF6F6F6.toInt(), a, 0.08f))
    val fraco = Color(misturar(0xFFA9ADAD.toInt(), a, 0.38f))
    /** Fundo da tela: do centro para a borda. */
    internal val centro = Color(misturar(0xFF030304.toInt(), c, 0.16f))
    internal val meio = Color(misturar(PRETO, c, 0.05f))
    internal val vidro = Color(misturar(0xFF050505.toInt(), c, 0.09f)).copy(alpha = 0.42f)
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
        fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.24.em,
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

/** O fundo do programa do PC: quase preto, um sopro da cor no meio e uma grade que some nas bordas. */
fun Modifier.fundo(p: Paleta): Modifier = background(Color.Black).drawWithCache {
    val centro = Offset(size.width / 2, size.height * 0.45f)
    val raio = (size.height * 0.78f).coerceAtLeast(1f)
    val luz = Brush.radialGradient(0f to p.centro, 0.55f to p.meio, 1f to Color.Black, center = centro, radius = raio)
    val fio = Brush.radialGradient(
        0.25f to p.acento.copy(alpha = 0.07f), 0.8f to Color.Transparent,
        center = Offset(size.width / 2, size.height / 2), radius = raio,
    )
    val passo = 56.dp.toPx()
    val traco = 1.dp.toPx()
    onDrawBehind {
        drawRect(luz)
        var x = passo
        while (x < size.width) {
            drawLine(fio, Offset(x, 0f), Offset(x, size.height), traco)
            x += passo
        }
        var y = passo
        while (y < size.height) {
            drawLine(fio, Offset(0f, y), Offset(size.width, y), traco)
            y += passo
        }
    }
}

/**
 * O brilho em volta do que está aceso. Antes de clip(): ele sai da borda.
 * Só do Android 9 em diante; nos mais antigos o desfoque não existe na placa de vídeo.
 */
fun Modifier.brilho(cor: Color, canto: Dp, alcance: Dp = 18.dp): Modifier = if (Build.VERSION.SDK_INT < 28) this else drawWithCache {
    val tinta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cor.toArgb()
        maskFilter = BlurMaskFilter(alcance.toPx() * 0.8f, BlurMaskFilter.Blur.NORMAL)
    }
    val r = min(canto.toPx(), size.minDimension / 2)
    onDrawBehind {
        drawIntoCanvas { it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, tinta) }
    }
}
