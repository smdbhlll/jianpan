package dev.jianpan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun CloudIcon(
    name: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    size: Dp = 24.dp,
    filled: Boolean = false,
) {
    Canvas(Modifier.size(size)) {
        val unit = this.size.width / 24f
        val stroke =
            Stroke(
                width = (if (filled) 2.0f else 1.85f) * unit,
                cap = StrokeCap.Round,
                join = StrokeJoin.Round,
            )
        fun path(vararg points: Float) {
            val p = Path()
            p.moveTo(points[0] * unit, points[1] * unit)
            for (i in 2 until points.size step 2) p.lineTo(points[i] * unit, points[i + 1] * unit)
            drawPath(p, color, style = stroke)
        }
        fun circle(x: Float, y: Float, r: Float) =
            drawCircle(color, r * unit, Offset(x * unit, y * unit), style = stroke)
        fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float, fillAlpha: Float = 0f) {
            if (fillAlpha > 0f) {
                drawRoundRect(
                    color = color.copy(alpha = fillAlpha),
                    topLeft = Offset(x * unit, y * unit),
                    size = Size(w * unit, h * unit),
                    cornerRadius = CornerRadius(r * unit, r * unit),
                    style = Fill,
                )
            }
            drawRoundRect(
                color = color,
                topLeft = Offset(x * unit, y * unit),
                size = Size(w * unit, h * unit),
                cornerRadius = CornerRadius(r * unit, r * unit),
                style = stroke,
            )
        }
        when (name) {
            "account" -> {
                circle(12f, 8f, 3.6f)
                val body =
                    Path().apply {
                        moveTo(4.5f * unit, 20.5f * unit)
                        cubicTo(
                            4.5f * unit,
                            16.2f * unit,
                            7.8f * unit,
                            14.2f * unit,
                            12f * unit,
                            14.2f * unit,
                        )
                        cubicTo(
                            16.2f * unit,
                            14.2f * unit,
                            19.5f * unit,
                            16.2f * unit,
                            19.5f * unit,
                            20.5f * unit,
                        )
                    }
                drawPath(body, color, style = stroke)
            }
            "appearance" -> {
                circle(12f, 12f, 4.2f)
                for (i in 0..7) {
                    val a = i * Math.PI / 4
                    path(
                        (12 + 7.4 * cos(a)).toFloat(),
                        (12 + 7.4 * sin(a)).toFloat(),
                        (12 + 9.6 * cos(a)).toFloat(),
                        (12 + 9.6 * sin(a)).toFloat(),
                    )
                }
            }
            "close" -> {
                path(6.5f, 6.5f, 17.5f, 17.5f)
                path(17.5f, 6.5f, 6.5f, 17.5f)
            }
            "lock" -> {
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(7.5f * unit, 3.5f * unit),
                    size = Size(9f * unit, 8f * unit),
                    style = stroke,
                )
                path(7.5f, 7.5f, 7.5f, 10.5f)
                path(16.5f, 7.5f, 16.5f, 10.5f)
                roundRect(4.5f, 10.5f, 15f, 10f, 3f, fillAlpha = 0.08f)
                drawCircle(color, 1.3f * unit, Offset(12f * unit, 15.2f * unit))
                path(12f, 15.5f, 12f, 17.8f)
            }
            "share" -> {
                circle(6f, 12f, 2.4f)
                circle(18f, 6f, 2.4f)
                circle(18f, 18f, 2.4f)
                path(8.2f, 10.9f, 15.8f, 7.1f)
                path(8.2f, 13.1f, 15.8f, 16.9f)
            }
            "chevron" -> {
                path(9.5f, 6f, 15.5f, 12f, 9.5f, 18f)
            }
            "down" -> path(6f, 9.5f, 12f, 15.5f, 18f, 9.5f)
            "refresh" -> {
                drawArc(
                    color,
                    35f,
                    290f,
                    false,
                    topLeft = Offset(4 * unit, 4 * unit),
                    size = Size(16 * unit, 16 * unit),
                    style = stroke,
                )
                path(16f, 3f, 20f, 7f, 15f, 7f)
            }
            "filter" -> {
                val funnel =
                    Path().apply {
                        moveTo(4f * unit, 5f * unit)
                        lineTo(20f * unit, 5f * unit)
                        lineTo(14f * unit, 12.2f * unit)
                        lineTo(14f * unit, 18.5f * unit)
                        lineTo(10f * unit, 20f * unit)
                        lineTo(10f * unit, 12.2f * unit)
                        close()
                    }
                drawPath(funnel, color, style = stroke)
            }
            "back" -> {
                path(15f, 5.5f, 8.5f, 12f, 15f, 18.5f)
            }
            "rename" -> {
                path(4.5f, 19.5f, 5.5f, 14.8f, 16.3f, 4f, 20f, 7.7f, 9.2f, 18.5f, 4.5f, 19.5f)
                path(13.8f, 6.5f, 17.5f, 10.2f)
            }
            "copy" -> {
                roundRect(8.5f, 8f, 11.5f, 12.5f, 2.5f)
                val back =
                    Path().apply {
                        moveTo(15.5f * unit, 4.5f * unit)
                        lineTo(6.5f * unit, 4.5f * unit)
                        quadraticTo(4f * unit, 4.5f * unit, 4f * unit, 7f * unit)
                        lineTo(4f * unit, 16.5f * unit)
                    }
                drawPath(back, color, style = stroke)
            }
            "move" -> {
                val box =
                    Path().apply {
                        moveTo(3.5f * unit, 7.5f * unit)
                        quadraticTo(3.5f * unit, 5.5f * unit, 5.5f * unit, 5.5f * unit)
                        lineTo(9.2f * unit, 5.5f * unit)
                        lineTo(11.2f * unit, 8f * unit)
                        lineTo(18.5f * unit, 8f * unit)
                        quadraticTo(20.5f * unit, 8f * unit, 20.5f * unit, 10f * unit)
                        lineTo(20.5f * unit, 17.5f * unit)
                        quadraticTo(20.5f * unit, 19.5f * unit, 18.5f * unit, 19.5f * unit)
                        lineTo(5.5f * unit, 19.5f * unit)
                        quadraticTo(3.5f * unit, 19.5f * unit, 3.5f * unit, 17.5f * unit)
                        close()
                    }
                drawPath(box, color, style = stroke)
                path(9.5f, 13.8f, 14.8f, 13.8f)
                path(12.5f, 11.5f, 14.8f, 13.8f, 12.5f, 16.1f)
            }
            "delete" -> {
                path(4.5f, 6.5f, 19.5f, 6.5f)
                val lid =
                    Path().apply {
                        moveTo(9f * unit, 6.5f * unit)
                        lineTo(9f * unit, 4.5f * unit)
                        quadraticTo(9f * unit, 3.5f * unit, 10f * unit, 3.5f * unit)
                        lineTo(14f * unit, 3.5f * unit)
                        quadraticTo(15f * unit, 3.5f * unit, 15f * unit, 4.5f * unit)
                        lineTo(15f * unit, 6.5f * unit)
                    }
                drawPath(lid, color, style = stroke)
                val bin =
                    Path().apply {
                        moveTo(6.5f * unit, 6.5f * unit)
                        lineTo(7.3f * unit, 18.6f * unit)
                        quadraticTo(7.4f * unit, 20.5f * unit, 9.3f * unit, 20.5f * unit)
                        lineTo(14.7f * unit, 20.5f * unit)
                        quadraticTo(16.6f * unit, 20.5f * unit, 16.7f * unit, 18.6f * unit)
                        lineTo(17.5f * unit, 6.5f * unit)
                    }
                drawPath(bin, color, style = stroke)
                path(10.2f, 10.5f, 10.2f, 16.5f)
                path(13.8f, 10.5f, 13.8f, 16.5f)
            }
            "info" -> {
                circle(12f, 12f, 9f)
                drawCircle(color, 1.15f * unit, Offset(12f * unit, 8f * unit))
                path(12f, 11.4f, 12f, 16.5f)
            }
            "check" -> {
                path(4.5f, 12.5f, 9.8f, 17.8f, 19.8f, 6.8f)
            }
            "home" -> {
                val house =
                    Path().apply {
                        moveTo(4f * unit, 10.5f * unit)
                        lineTo(12f * unit, 4f * unit)
                        lineTo(20f * unit, 10.5f * unit)
                        lineTo(20f * unit, 18.5f * unit)
                        quadraticTo(20f * unit, 20.2f * unit, 18.3f * unit, 20.2f * unit)
                        lineTo(5.7f * unit, 20.2f * unit)
                        quadraticTo(4f * unit, 20.2f * unit, 4f * unit, 18.5f * unit)
                        close()
                    }
                if (filled) drawPath(house, color.copy(alpha = 0.16f), style = Fill)
                drawPath(house, color, style = stroke)
                path(9.6f, 20.2f, 9.6f, 14.5f, 14.4f, 14.5f, 14.4f, 20.2f)
            }
            "transfer" -> {
                path(7.5f, 4.5f, 7.5f, 19.5f)
                path(4f, 16f, 7.5f, 19.5f, 11f, 16f)
                path(16.5f, 19.5f, 16.5f, 4.5f)
                path(13f, 8f, 16.5f, 4.5f, 20f, 8f)
            }
            "settings" -> {
                if (filled) {
                    drawCircle(color.copy(alpha = 0.16f), 6.4f * unit, Offset(12f * unit, 12f * unit))
                }
                circle(12f, 12f, 6.4f)
                circle(12f, 12f, 2.3f)
                for (i in 0..5) {
                    val a = i * Math.PI / 3
                    path(
                        (12 + 7.2 * cos(a)).toFloat(),
                        (12 + 7.2 * sin(a)).toFloat(),
                        (12 + 9.4 * cos(a)).toFloat(),
                        (12 + 9.4 * sin(a)).toFloat(),
                    )
                }
            }
            "search" -> {
                if (filled) {
                    drawCircle(color.copy(alpha = 0.16f), 6.5f * unit, Offset(10.5f * unit, 10.5f * unit))
                }
                circle(10.5f, 10.5f, 6.5f)
                path(15.4f, 15.4f, 20.2f, 20.2f)
            }
            "more" -> {
                listOf(5.5f, 12f, 18.5f).forEach {
                    drawCircle(color, 1.5f * unit, Offset(12 * unit, it * unit))
                }
            }
            "folder" -> {
                val backTab =
                    Path().apply {
                        moveTo(2.8f * unit, 7.2f * unit)
                        quadraticTo(2.8f * unit, 5f * unit, 5f * unit, 5f * unit)
                        lineTo(9.4f * unit, 5f * unit)
                        quadraticTo(10.6f * unit, 5f * unit, 11.4f * unit, 6f * unit)
                        lineTo(12.5f * unit, 7.5f * unit)
                        lineTo(19f * unit, 7.5f * unit)
                        quadraticTo(21.2f * unit, 7.5f * unit, 21.2f * unit, 9.7f * unit)
                        lineTo(21.2f * unit, 17.6f * unit)
                        quadraticTo(21.2f * unit, 19.8f * unit, 19f * unit, 19.8f * unit)
                        lineTo(5f * unit, 19.8f * unit)
                        quadraticTo(2.8f * unit, 19.8f * unit, 2.8f * unit, 17.6f * unit)
                        close()
                    }
                drawPath(backTab, color.copy(alpha = 0.24f), style = Fill)
                val frontBody =
                    Path().apply {
                        moveTo(2.8f * unit, 9.6f * unit)
                        quadraticTo(2.8f * unit, 8.2f * unit, 4.2f * unit, 8.2f * unit)
                        lineTo(19.8f * unit, 8.2f * unit)
                        quadraticTo(21.2f * unit, 8.2f * unit, 21.2f * unit, 9.6f * unit)
                        lineTo(21.2f * unit, 17.6f * unit)
                        quadraticTo(21.2f * unit, 19.8f * unit, 19f * unit, 19.8f * unit)
                        lineTo(5f * unit, 19.8f * unit)
                        quadraticTo(2.8f * unit, 19.8f * unit, 2.8f * unit, 17.6f * unit)
                        close()
                    }
                drawPath(frontBody, color, style = Fill)
            }
            "video" -> {
                roundRect(3.2f, 4.8f, 17.6f, 14.4f, 3.2f, fillAlpha = 0.12f)
                val play =
                    Path().apply {
                        moveTo(10.2f * unit, 9f * unit)
                        lineTo(15.6f * unit, 12f * unit)
                        lineTo(10.2f * unit, 15f * unit)
                        close()
                    }
                drawPath(play, color, style = Fill)
            }
            "audio" -> {
                path(9.5f, 17f, 9.5f, 6f, 19.5f, 4.2f, 19.5f, 15f)
                drawCircle(color, 2.5f * unit, Offset(7f * unit, 17.5f * unit))
                drawCircle(color, 2.5f * unit, Offset(17f * unit, 15.5f * unit))
            }
            "image" -> {
                roundRect(3.5f, 3.8f, 17f, 16.4f, 3.2f, fillAlpha = 0.1f)
                drawCircle(color, 1.6f * unit, Offset(8.6f * unit, 8.8f * unit))
                path(4.5f, 17.8f, 9.5f, 13f, 13f, 16.2f, 16.2f, 12.6f, 19.8f, 16.8f)
            }
            "upload",
            "download" -> {
                val down = name == "download"
                path(12f, if (down) 4f else 16.5f, 12f, if (down) 16.5f else 4f)
                path(
                    7.5f,
                    if (down) 12f else 8.5f,
                    12f,
                    if (down) 16.5f else 4f,
                    16.5f,
                    if (down) 12f else 8.5f,
                )
                val tray =
                    Path().apply {
                        moveTo(4.2f * unit, 16.8f * unit)
                        lineTo(4.2f * unit, 18.2f * unit)
                        quadraticTo(4.2f * unit, 20.2f * unit, 6.2f * unit, 20.2f * unit)
                        lineTo(17.8f * unit, 20.2f * unit)
                        quadraticTo(19.8f * unit, 20.2f * unit, 19.8f * unit, 18.2f * unit)
                        lineTo(19.8f * unit, 16.8f * unit)
                    }
                drawPath(tray, color, style = stroke)
            }
            "sort" -> {
                path(4.5f, 6.5f, 19.5f, 6.5f)
                path(4.5f, 12f, 15f, 12f)
                path(4.5f, 17.5f, 10.5f, 17.5f)
            }
            "empty" -> {
                roundRect(3.5f, 8.5f, 17f, 11.5f, 2.8f, fillAlpha = 0.08f)
                path(4.2f, 9f, 7.2f, 4.2f, 16.8f, 4.2f, 19.8f, 9f)
                path(9.5f, 13.8f, 14.5f, 13.8f)
            }
            "add" -> {
                path(12f, 5.5f, 12f, 18.5f)
                path(5.5f, 12f, 18.5f, 12f)
            }
            else -> {
                val doc =
                    Path().apply {
                        moveTo(7.2f * unit, 3.2f * unit)
                        lineTo(14.5f * unit, 3.2f * unit)
                        lineTo(19.2f * unit, 7.9f * unit)
                        lineTo(19.2f * unit, 18.8f * unit)
                        quadraticTo(19.2f * unit, 20.8f * unit, 17.2f * unit, 20.8f * unit)
                        lineTo(7.2f * unit, 20.8f * unit)
                        quadraticTo(5.2f * unit, 20.8f * unit, 5.2f * unit, 18.8f * unit)
                        lineTo(5.2f * unit, 5.2f * unit)
                        quadraticTo(5.2f * unit, 3.2f * unit, 7.2f * unit, 3.2f * unit)
                        close()
                    }
                drawPath(doc, color.copy(alpha = 0.09f), style = Fill)
                drawPath(doc, color, style = stroke)
                path(14.2f, 3.5f, 14.2f, 8.2f, 18.9f, 8.2f)
                path(8.5f, 12.6f, 15.8f, 12.6f)
                path(8.5f, 16.4f, 13.8f, 16.4f)
            }
        }
    }
}
