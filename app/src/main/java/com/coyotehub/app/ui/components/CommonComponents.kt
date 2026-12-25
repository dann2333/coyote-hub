package com.coyotehub.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coyotehub.app.data.DeviceType
import com.coyotehub.app.ui.theme.HubColors
import com.coyotehub.app.waveform.PulseStep

@Composable
fun HubCard(
    modifier: Modifier = Modifier,
    borderColor: Color = HubColors.Border,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(HubColors.Surface)
            .border(1.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(12.dp)
    ) {
        content()
    }
}

@Composable
fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text = text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun DeviceTypeBadge(type: DeviceType) {
    val color = when (type) {
        DeviceType.COYOTE_V3 -> HubColors.Cyan
        DeviceType.COYOTE_V2 -> HubColors.Teal
        DeviceType.PAWPRINT_V1, DeviceType.PAWPRINT_V2 -> HubColors.Amber
        DeviceType.CIVET -> HubColors.Violet
        DeviceType.OPOSSUM -> Color(0xFFFF80AB)
        DeviceType.UNKNOWN_CANDIDATE -> HubColors.TextSecondary
    }
    StatusPill(type.shortLabel, color)
}

@Composable
fun MiniPulseBars(values: List<Int>, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.height(22.dp).width(44.dp)) {
        val barCount = 4
        val gap = 4f
        val barW = (size.width - gap * (barCount - 1)) / barCount
        for (i in 0 until barCount) {
            val v = (values.getOrNull(i) ?: 0).coerceIn(0, 100) / 100f
            val h = (size.height * v).coerceAtLeast(3f)
            drawRoundRect(
                color = if (v > 0.02f) color else HubColors.Border,
                topLeft = Offset(i * (barW + gap), size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(3f, 3f)
            )
        }
    }
}

@Composable
fun WaveformPreviewCanvas(
    steps: List<PulseStep>,
    color: Color = HubColors.Cyan,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(84.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(HubColors.Bg)
            .border(1.dp, HubColors.Border, RoundedCornerShape(10.dp))
            .padding(8.dp)
    ) {
        if (steps.isEmpty()) return@Canvas
        // 背景网格
        drawLine(HubColors.Border.copy(alpha = 0.5f), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), 1f)
        val path = Path()
        val fill = Path()
        val stepX = if (steps.size <= 1) size.width else size.width / (steps.size - 1)
        steps.forEachIndexed { idx, s ->
            val x = idx * stepX
            val y = size.height - (s.intensity.coerceIn(0, 100) / 100f) * size.height
            if (idx == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, size.height)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(size.width, size.height)
        fill.close()
        drawPath(fill, color.copy(alpha = 0.16f))
        drawPath(path, color, style = Stroke(width = 3f))
    }
}

@Composable
fun SectionHeader(title: String, subtitle: String? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start,
        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(4.dp, 16.dp)
                .clip(CircleShape)
                .background(HubColors.Cyan)
        )
        Spacer(Modifier.width(8.dp))
        Text(title, color = HubColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(subtitle, color = HubColors.TextSecondary, fontSize = 11.sp)
        }
    }
}
