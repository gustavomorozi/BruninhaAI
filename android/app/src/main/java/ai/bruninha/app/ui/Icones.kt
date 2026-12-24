package ai.bruninha.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Traços de 24x24; a cor vem de quem desenha (Icon). */
object Icones {
    val Microfone = traco("M12 3a3 3 0 0 0 -3 3v6a3 3 0 0 0 6 0v-6a3 3 0 0 0 -3 -3zM5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3")
    val Parar = traco("M7 7h10v10h-10z", cheio = true)
    val Enviar = traco("M21 3L10 14M21 3l-7 18l-4 -7l-7 -4z")
    val Ajustes = traco("M4 8h9M17 8h3M4 16h3M11 16h9M15 5.5v5M9 13.5v5")
    val Voltar = traco("M20 12h-15M11 6l-6 6l6 6")
    val Fechar = traco("M6 6l12 12M18 6l-12 12")
    val Lixeira = traco("M4 7h16M9 7v-3h6v3M6 7l1 13h10l1 -13M10 11v5M14 11v5")
    val Teclado = traco("M3 6h18v12h-18zM7 10h0.1M11 10h0.1M15 10h0.1M8 14h8")
    val Abrir = traco("M14 4h6v6M20 4l-9 9M18 14v6h-14v-14h6")
    val Cadeado = traco("M6 11h12v9h-12zM8 11v-3a4 4 0 0 1 8 0v3")
    val Baixo = traco("M6 9l6 6l6 -6")
    val Certo = traco("M5 12.5l4.5 4.5l9.5 -10")

    val Casa = traco("M4 11l8 -7l8 7M6 10v10h12v-10M10 20v-5h4v5")
    val Camera = traco("M4 8h4l2 -3h4l2 3h4v11h-16zM12 10a3.2 3.2 0 1 0 0.1 0")
    val Paineis = traco("M4 20h16M6 16v-4M12 16v-10M18 16v-7")

    private fun traco(desenho: String, cheio: Boolean = false): ImageVector =
        ImageVector.Builder(
            defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
        ).addPath(
            pathData = addPathNodes(desenho),
            fill = if (cheio) SolidColor(Color.White) else null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
}
