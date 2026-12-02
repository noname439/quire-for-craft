package com.xs.quire.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xs.quire.ui.theme.Q
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** iOS-style navigation bar: back chevron with label on the left, actions on the right. */
@Composable
fun TopBar(
    backLabel: String?,
    onBack: (() -> Unit)?,
    title: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(48.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBackIos, null, tint = Q.c.accent, modifier = Modifier.size(18.dp))
                if (backLabel != null) Text(backLabel, color = Q.c.accent, fontSize = 17.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
            }
        } else Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            if (title != null) Text(title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Q.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), content = actions)
    }
}

@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text, fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Q.c.text,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp),
        maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text.uppercase(), fontSize = 13.sp, color = Q.c.secondary, letterSpacing = 0.3.sp,
        modifier = Modifier.padding(start = 36.dp, top = 22.dp, bottom = 6.dp),
    )
}

/** Rounded white card holding rows, like an iOS inset grouped list. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Q.c.card),
        content = content,
    )
}

@Composable
fun GroupRow(
    title: String,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    subtitle: String? = null,
    trailing: String? = null,
    indent: Int = 0,
    showDivider: Boolean = true,
    chevron: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 46.dp)
                .padding(start = 16.dp + (indent * 18).dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke()
            if (icon != null) {
                Icon(icon, null, tint = iconTint ?: Q.c.accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 17.sp, color = Q.c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!subtitle.isNullOrBlank()) Text(subtitle, fontSize = 14.sp, color = Q.c.secondary, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, lineHeight = 18.sp)
            }
            trailingContent?.invoke()
            if (trailing != null) Text(trailing, fontSize = 15.sp, color = Q.c.secondary, modifier = Modifier.padding(start = 8.dp))
            if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Q.c.tertiary)
        }
        if (showDivider) HorizontalDivider(Modifier.padding(start = if (icon != null) 50.dp + (indent * 18).dp else 16.dp), color = Q.c.separator, thickness = 0.5.dp)
    }
}

val ListPadding = PaddingValues(bottom = 120.dp)

/** "Today 14:05", "Yesterday", "Mon", "3 Nov", "3 Nov 2024". */
fun friendlyDate(iso: String?): String {
    if (iso == null) return ""
    return runCatching {
        val inst = Instant.parse(iso)
        val z = ZoneId.systemDefault()
        val d = inst.atZone(z).toLocalDate()
        val today = LocalDate.now(z)
        val days = ChronoUnit.DAYS.between(d, today)
        when {
            days == 0L -> DateTimeFormatter.ofPattern("HH:mm").format(inst.atZone(z))
            days == 1L -> "Yesterday"
            days in 2..6 -> DateTimeFormatter.ofPattern("EEE").format(d)
            d.year == today.year -> DateTimeFormatter.ofPattern("d MMM").format(d)
            else -> DateTimeFormatter.ofPattern("d MMM yyyy").format(d)
        }
    }.getOrDefault("")
}

fun agoText(millis: Long): String {
    if (millis == 0L) return "never"
    val s = (System.currentTimeMillis() - millis) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86400 -> "${s / 3600} h ago"
        else -> "${s / 86400} d ago"
    }
}
