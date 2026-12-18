package app.nimbus

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.cos
import kotlin.math.sin

private val SunColor = Color(0xFFF7B733)
private val MoonColor = Color(0xFFE8E4C9)
private val CloudLight = Color(0xFFDCE3EC)
private val CloudDark = Color(0xFF8E9AAB)
private val DropColor = Color(0xFF4FA3F7)
private val BoltColor = Color(0xFFFFD34E)

/** Flat weather icon drawn in a square on a 0..1 grid, one look per [Sky]. */
@Composable
fun WeatherIcon(sky: Sky, modifier: Modifier, night: Boolean = false) = Canvas(modifier) {
    val u = size.minDimension
    when (sky) {
        Sky.Clear -> if (night) moon(Offset(.5f, .5f), .3f, u) else sun(Offset(.5f, .5f), .22f, u)
        Sky.Partly -> {
            if (night) moon(Offset(.62f, .34f), .22f, u) else sun(Offset(.62f, .36f), .17f, u)
            cloud(Offset(.44f, .62f), .9f, CloudLight, u)
        }
        Sky.Cloudy -> { cloud(Offset(.6f, .42f), .7f, CloudDark, u); cloud(Offset(.45f, .58f), 1f, CloudLight, u) }
        Sky.Fog -> {
            cloud(Offset(.5f, .4f), .9f, CloudDark, u)
            listOf(.66f to .2f, .76f to .3f, .86f to .24f).forEach { (y, x) ->
                drawLine(CloudLight, Offset(x * u, y * u), Offset((x + .52f) * u, y * u), .05f * u, StrokeCap.Round)
            }
        }
        Sky.Drizzle -> { cloud(Offset(.5f, .4f), 1f, CloudLight, u); drops(listOf(.36f, .56f), short = true, u) }
        Sky.Rain -> { cloud(Offset(.5f, .4f), 1f, CloudDark, u); drops(listOf(.3f, .48f, .66f), short = false, u) }
        Sky.Snow -> {
            cloud(Offset(.5f, .4f), 1f, CloudLight, u)
            listOf(.32f to .74f, .5f to .84f, .68f to .74f).forEach { (x, y) -> drawCircle(Color.White, .045f * u, Offset(x * u, y * u)) }
        }
        Sky.Storm -> {
            cloud(Offset(.5f, .38f), 1f, CloudDark, u)
            val bolt = Path().apply {
                moveTo(.54f * u, .56f * u); lineTo(.4f * u, .76f * u); lineTo(.5f * u, .76f * u)
                lineTo(.44f * u, .94f * u); lineTo(.62f * u, .7f * u); lineTo(.52f * u, .7f * u); close()
            }
            drawPath(bolt, BoltColor)
        }
    }
}

/** Crescent: a disc with an equal disc cut out of its upper right. */
private fun DrawScope.moon(c: Offset, r: Float, u: Float) {
    val disc = Path().apply { addOval(Rect(Offset(c.x * u, c.y * u), r * u)) }
    // same-size disc shifted diagonally: inner edge curves like the outer one, tips come to points
    val bite = Path().apply { addOval(Rect(Offset((c.x + r * .42f) * u, (c.y - r * .42f) * u), r * u)) }
    drawPath(Path().apply { op(disc, bite, PathOperation.Difference) }, MoonColor)
}

private fun DrawScope.sun(c: Offset, r: Float, u: Float) {
    val center = Offset(c.x * u, c.y * u)
    repeat(8) { i ->
        val a = i * Math.PI / 4
        val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
        drawLine(SunColor, center + dir * (r * 1.35f * u), center + dir * (r * 1.75f * u), .05f * u, StrokeCap.Round)
    }
    drawCircle(SunColor, r * u, center)
}

/** A cloud centred at [c]: flat base plus two bumps, [s] scales it. */
private fun DrawScope.cloud(c: Offset, s: Float, color: Color, u: Float) {
    val w = .62f * s * u
    val h = .2f * s * u
    val left = c.x * u - w / 2
    val base = c.y * u
    drawCircle(color, .15f * s * u, Offset(left + w * .34f, base - h * .35f))
    drawCircle(color, .19f * s * u, Offset(left + w * .62f, base - h * .55f))
    drawRoundRect(color, Offset(left, base - h / 2), Size(w, h), CornerRadius(h / 2))
}

private fun DrawScope.drops(xs: List<Float>, short: Boolean, u: Float) {
    val len = if (short) .1f else .18f
    xs.forEach { x ->
        drawLine(DropColor, Offset(x * u, .64f * u), Offset((x - .05f) * u, (.64f + len) * u), .055f * u, StrokeCap.Round)
    }
}
