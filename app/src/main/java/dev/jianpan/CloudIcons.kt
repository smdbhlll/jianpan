package dev.jianpan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
fun CloudIcon(
    name: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    size: androidx.compose.ui.unit.Dp = 24.dp,
) {
    Canvas(Modifier.size(size)) {
        val unit = this.size.width / 24f
        val stroke =
            Stroke(
                width = 1.8f * unit,
                cap = StrokeCap.Round,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            )
        fun path(vararg points: Float) {
            val p = Path()
            p.moveTo(points[0] * unit, points[1] * unit)
            for (i in 2 until points.size step 2) p.lineTo(points[i] * unit, points[i + 1] * unit)
            drawPath(p, color, style = stroke)
        }
        fun circle(x: Float, y: Float, r: Float) =
            drawCircle(color, r * unit, Offset(x * unit, y * unit), style = stroke)
        when (name) {
            "account" -> {
                circle(12f, 8f, 4f)
                path(4f, 21f, 4f, 19f, 6f, 15f, 18f, 15f, 20f, 19f, 20f, 21f)
            }
            "appearance" -> {
                circle(12f, 12f, 5f)
                for (i in 0..7) {
                    val a = i * Math.PI / 4
                    path(
                        (12 + 8 * kotlin.math.cos(a)).toFloat(),
                        (12 + 8 * kotlin.math.sin(a)).toFloat(),
                        (12 + 10 * kotlin.math.cos(a)).toFloat(),
                        (12 + 10 * kotlin.math.sin(a)).toFloat(),
                    )
                }
            }
            "close" -> {
                path(6f, 6f, 18f, 18f)
                path(18f, 6f, 6f, 18f)
            }
            "lock" -> {
                path(7f, 10f, 7f, 6f, 9f, 3f, 15f, 3f, 17f, 6f, 17f, 10f)
                path(4f, 10f, 20f, 10f, 20f, 21f, 4f, 21f, 4f, 10f)
                path(12f, 14f, 12f, 17f)
            }
            "share" -> {
                circle(5f, 12f, 2.5f)
                circle(19f, 5f, 2.5f)
                circle(19f, 19f, 2.5f)
                path(7f, 11f, 17f, 6f)
                path(7f, 13f, 17f, 18f)
            }
            "chevron" -> {
                path(9f, 5f, 16f, 12f, 9f, 19f)
            }
            "refresh" -> {
                drawArc(
                    color,
                    35f,
                    290f,
                    false,
                    topLeft = Offset(4 * unit, 4 * unit),
                    size = androidx.compose.ui.geometry.Size(16 * unit, 16 * unit),
                    style = stroke,
                )
                path(16f, 3f, 20f, 7f, 15f, 7f)
            }
            "filter" -> {
                path(3f, 4f, 21f, 4f, 14f, 12f, 14f, 19f, 10f, 21f, 10f, 12f, 3f, 4f)
            }
            "back" -> {
                path(15f, 4f, 7f, 12f, 15f, 20f)
            }
            "rename" -> {
                path(4f, 20f, 5f, 15f, 17f, 3f, 21f, 7f, 9f, 19f, 4f, 20f)
                path(14f, 6f, 18f, 10f)
            }
            "copy" -> {
                path(8f, 7f, 21f, 7f, 21f, 21f, 8f, 21f, 8f, 7f)
                path(16f, 3f, 3f, 3f, 3f, 17f)
            }
            "move" -> {
                path(3f, 7f, 9f, 7f, 11f, 10f, 21f, 10f, 21f, 21f, 3f, 21f, 3f, 7f)
                path(12f, 3f, 20f, 3f, 20f, 7f)
                path(15f, 6f, 20f, 3f)
            }
            "delete" -> {
                path(4f, 6f, 20f, 6f)
                path(8f, 6f, 8f, 3f, 16f, 3f, 16f, 6f)
                path(6f, 6f, 7f, 21f, 17f, 21f, 18f, 6f)
                path(10f, 10f, 10f, 17f)
                path(14f, 10f, 14f, 17f)
            }
            "info" -> {
                circle(12f, 12f, 9f)
                circle(12f, 7f, .5f)
                path(12f, 11f, 12f, 17f)
            }
            "check" -> {
                path(4f, 12f, 10f, 18f, 21f, 6f)
            }
            "home" -> {
                path(3f, 10f, 12f, 3f, 21f, 10f)
                path(5f, 9f, 5f, 21f, 10f, 21f, 10f, 15f, 14f, 15f, 14f, 21f, 19f, 21f, 19f, 9f)
            }
            "transfer" -> {
                path(7f, 3f, 7f, 20f, 3f, 16f)
                path(7f, 20f, 11f, 16f)
                path(17f, 21f, 17f, 4f, 13f, 8f)
                path(17f, 4f, 21f, 8f)
            }
            "settings" -> {
                circle(12f, 12f, 7f)
                circle(12f, 12f, 2.5f)
                for (i in 0..7) {
                    val a = i * Math.PI / 4
                    path(
                        (12 + 8 * kotlin.math.cos(a)).toFloat(),
                        (12 + 8 * kotlin.math.sin(a)).toFloat(),
                        (12 + 10 * kotlin.math.cos(a)).toFloat(),
                        (12 + 10 * kotlin.math.sin(a)).toFloat(),
                    )
                }
            }
            "search" -> {
                circle(10f, 10f, 6.5f)
                path(15f, 15f, 21f, 21f)
            }
            "more" -> {
                listOf(5f, 12f, 19f).forEach {
                    drawCircle(color, 1.5f * unit, Offset(12 * unit, it * unit))
                }
            }
            "folder" -> {
                val p = Path()
                p.moveTo(2 * unit, 6 * unit)
                p.lineTo(9 * unit, 6 * unit)
                p.lineTo(11 * unit, 9 * unit)
                p.lineTo(22 * unit, 9 * unit)
                p.lineTo(21 * unit, 20 * unit)
                p.lineTo(3 * unit, 20 * unit)
                p.close()
                drawPath(p, color)
                path(3f, 7f, 3f, 4f, 9f, 4f, 11f, 7f, 20f, 7f)
            }
            "video" -> {
                path(3f, 4f, 21f, 4f, 21f, 20f, 3f, 20f, 3f, 4f)
                path(10f, 8f, 16f, 12f, 10f, 16f, 10f, 8f)
            }
            "audio" -> {
                path(9f, 17f, 9f, 5f, 20f, 3f, 20f, 15f)
                circle(6f, 18f, 3f)
                circle(17f, 16f, 3f)
            }
            "image" -> {
                path(3f, 3f, 21f, 3f, 21f, 21f, 3f, 21f, 3f, 3f)
                circle(8f, 8f, 2f)
                path(3f, 19f, 9f, 13f, 13f, 17f, 17f, 12f, 21f, 17f)
            }
            "upload",
            "download" -> {
                val down = name == "download"
                path(12f, if (down) 3f else 18f, 12f, if (down) 18f else 3f)
                path(
                    7f,
                    if (down) 13f else 8f,
                    12f,
                    if (down) 18f else 3f,
                    17f,
                    if (down) 13f else 8f,
                )
                path(3f, 18f, 3f, 22f, 21f, 22f, 21f, 18f)
            }
            "sort" -> {
                path(4f, 5f, 20f, 5f)
                path(4f, 12f, 15f, 12f)
                path(4f, 19f, 10f, 19f)
            }
            "empty" -> {
                path(3f, 8f, 21f, 8f, 21f, 21f, 3f, 21f, 3f, 8f)
                path(3f, 8f, 7f, 3f, 17f, 3f, 21f, 8f)
                path(9f, 14f, 15f, 14f)
            }
            else -> {
                path(5f, 2f, 15f, 2f, 20f, 7f, 20f, 22f, 5f, 22f, 5f, 2f)
                path(15f, 2f, 15f, 7f, 20f, 7f)
                path(8f, 12f, 17f, 12f)
                path(8f, 17f, 15f, 17f)
            }
        }
    }
}
