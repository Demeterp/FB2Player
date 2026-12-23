package org.fb2player.check.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object SettingsPalette {
    val Night = Color(0xFF0E0C0B)
    val Panel = Color(0xFF28231F)
    val PanelAlt = Color(0xFF1F1B18)
    val Amber = Color(0xFFFFB342)
    val Cream = Color(0xFFFFEEDD)
    val Muted = Color(0xFFCABFB4)
    val Divider = Color(0xFF50473F)
    val Danger = Color(0xFFE57373)
}

@Composable
internal fun SettingsButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: ImageVector? = null,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 50.dp),
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) SettingsPalette.Amber else SettingsPalette.Panel,
            contentColor = if (primary) SettingsPalette.Night else SettingsPalette.Cream
        ),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            label,
            fontSize = if (primary) 17.sp else 16.sp,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium
        )
    }
}
