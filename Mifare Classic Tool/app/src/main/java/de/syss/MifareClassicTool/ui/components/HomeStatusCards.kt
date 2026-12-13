package de.syss.MifareClassicTool.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 首页状态卡的语义色调。只表达"好 / 需要注意 / 不可用"三种语气，
 * 具体颜色由 [statusToneColors] 按浅色 / 深色主题解析，避免在调用处散落色值。
 */
enum class StatusTone { Success, Warning, Danger }

private data class StatusToneColors(
    val container: Color,
    val border: Color,
    val accent: Color,
    val onContainer: Color,
    val iconBed: Color
)

@Composable
private fun statusToneColors(tone: StatusTone): StatusToneColors {
    val dark = isSystemInDarkTheme()
    return when (tone) {
        StatusTone.Success -> if (dark) StatusToneColors(
            container = Color(0xFF11301F),
            border = Color(0xFF1F5C3A),
            accent = Color(0xFF57D08C),
            onContainer = Color(0xFFD9F5E4),
            iconBed = Color(0x3357D08C)
        ) else StatusToneColors(
            container = Color(0xFFE7F7ED),
            border = Color(0xFFB6E6C9),
            accent = Color(0xFF0B7A43),
            onContainer = Color(0xFF0B3D24),
            iconBed = Color(0x1F0B7A43)
        )

        StatusTone.Warning -> if (dark) StatusToneColors(
            container = Color(0xFF32240F),
            border = Color(0xFF6A5220),
            accent = Color(0xFFF0B45E),
            onContainer = Color(0xFFFFE9C7),
            iconBed = Color(0x33F0B45E)
        ) else StatusToneColors(
            container = Color(0xFFFFF3E0),
            border = Color(0xFFF2D3A2),
            accent = Color(0xFFB26A00),
            onContainer = Color(0xFF4A2E00),
            iconBed = Color(0x1FB26A00)
        )

        StatusTone.Danger -> if (dark) StatusToneColors(
            container = Color(0xFF3A1A1C),
            border = Color(0xFF6B2B2F),
            accent = Color(0xFFFF8A8A),
            onContainer = Color(0xFFFFDADA),
            iconBed = Color(0x33FF8A8A)
        ) else StatusToneColors(
            container = Color(0xFFFDECEC),
            border = Color(0xFFF2C4C4),
            accent = Color(0xFFB3261E),
            onContainer = Color(0xFF4A1513),
            iconBed = Color(0x1FB3261E)
        )
    }
}

/**
 * GhostLock 风格的大号状态卡：左侧标题 + 副标题，右侧放大状态图形，
 * 大圆角、状态色底、明显层次感。
 */
@Composable
fun MctHeroStatusCard(
    title: String,
    subtitle: String,
    tone: StatusTone,
    icon: Painter,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val colors = statusToneColors(tone)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.container,
        border = BorderStroke(1.dp, colors.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 21.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onContainer
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                    color = colors.onContainer.copy(alpha = 0.78f)
                )
                if (!actionText.isNullOrBlank() && onActionClick != null) {
                    Spacer(Modifier.height(14.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = colors.accent,
                        modifier = Modifier.clickable(role = Role.Button, onClick = onActionClick)
                    ) {
                        Text(
                            text = actionText,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSystemInDarkTheme()) Color(0xFF10230F) else Color.White
                        )
                    }
                }
            }

            Spacer(Modifier.width(14.dp))

            Box(
                modifier = Modifier
                    .size(78.dp)
                    .clip(CircleShape)
                    .background(colors.iconBed),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = colors.accent
                )
            }
        }
    }
}

/**
 * 首页"设备与 NFC 信息"卡：左标签右取值的两列概览，语气低于主状态卡，
 * 只做信息展示，不接受点击。
 */
@Composable
fun MctDeviceInfoCard(
    title: String,
    rows: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = title,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = row.first,
                            modifier = Modifier.width(68.dp),
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = row.second,
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}
