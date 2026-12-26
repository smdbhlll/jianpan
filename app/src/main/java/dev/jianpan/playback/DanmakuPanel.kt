package dev.jianpan.playback

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.jianpan.*
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text

@Composable
internal fun DanmakuPanel(session: DanmakuSession, portrait: Boolean, pick: () -> Unit) {
    val style = session.style
    val area = style.area(portrait)
    Column(Modifier.padding(horizontal = CloudSpacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 52.dp)) {
            Column(Modifier.weight(1f)) {
                Text("显示弹幕", style = CloudType.bodyLarge, color = CloudColors.primary)
                Text(session.status, style = CloudType.bodySmall, color = CloudMuted)
            }
            CloudSwitch(session.enabled, onCheckedChange = session::show)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CloudSpacing.md)) {
            Box(
                Modifier.size(if (portrait) 29.dp else 50.dp, if (portrait) 50.dp else 29.dp)
                    .clip(RoundedCornerShape(5.dp)).background(CloudColors.cardSurfaceMuted),
            ) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(area / 100f).background(CloudBlue))
            }
            Column(Modifier.weight(1f)) {
                ControlSlider(if (portrait) "竖屏弹幕区域" else "横屏弹幕区域", area, 10..100) {
                    session.changeStyle(if (portrait) style.copy(portraitArea = it) else style.copy(landscapeArea = it))
                }
            }
        }
        Text("从画面顶部开始，横竖屏分别记忆", style = CloudType.bodySmall, color = CloudMuted)
        ControlSlider("不透明度", style.opacity, 10..100) { session.changeStyle(style.copy(opacity = it)) }
        ControlSlider("字体大小", style.font, 50..200) { session.changeStyle(style.copy(font = it)) }
        ControlSlider("滚动速度", style.speed, 50..200, ((style.speed / 100f).toString() + "×")) {
            session.changeStyle(style.copy(speed = it))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = CloudSpacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("本视频时间偏移", style = CloudType.bodyMedium, color = CloudColors.primary)
            val offset = session.offsetMs
            Text((if (offset > 0) "+" else "") + (offset / 1000f) + " 秒", style = CloudType.labelMedium, color = CloudBlue)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for ((label, delta) in listOf("−1" to -1000, "−0.1" to -100, "归零" to 0, "+0.1" to 100, "+1" to 1000)) {
                CloudTextButton(
                    modifier = Modifier.weight(1f),
                    onClick = { session.changeOffset(if (delta == 0) 0 else session.offsetMs + delta) },
                ) { Text(label, style = CloudType.labelMedium) }
            }
        }
        Toggle("自动加载同名弹幕", session.automatic, session::autoLoad)
        Toggle("显示发送者昵称", style.nicknames) { session.changeStyle(style.copy(nicknames = it)) }
        Toggle("文字描边", style.outline) { session.changeStyle(style.copy(outline = it)) }
        Toggle("防止重叠", style.avoidOverlap) { session.changeStyle(style.copy(avoidOverlap = it)) }
        Toggle("画中画弹幕", style.inPip) { session.changeStyle(style.copy(inPip = it)) }
    }
    CloudMenuLink("重新查找同名弹幕") { session.load(refresh = true) }
    CloudMenuLink("手动加载本地 XML", onClick = pick)
    CloudMenuLink("恢复弹幕默认设置", onClick = session::reset)
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.heightIn(min = CloudSpacing.touch), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = CloudType.bodyLarge, color = CloudColors.primary)
        CloudSwitch(value, onCheckedChange = change)
    }
}

@Composable
private fun ControlSlider(
    label: String,
    value: Int,
    range: IntRange,
    display: String = "$value%",
    change: (Int) -> Unit,
) {
    val span = range.last - range.first
    Row(Modifier.fillMaxWidth().padding(top = CloudSpacing.md), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = CloudType.bodyMedium, color = CloudColors.primary)
        Text(display, style = CloudType.labelMedium, color = CloudBlue)
    }
    Slider(
        value = (value - range.first).toFloat() / span,
        onValueChange = { change((range.first + it * span).roundToInt().coerceIn(range)) },
        modifier = Modifier.fillMaxWidth().padding(vertical = CloudSpacing.sm).semantics { contentDescription = label },
        height = 22.dp,
        colors = SliderDefaults.sliderColors(
            foregroundColor = CloudBlue,
            backgroundColor = CloudColors.cardSurfaceMuted,
            thumbColor = FixedColor.white,
        ),
        hapticEffect = SliderDefaults.SliderHapticEffect.Edge,
    )
}
