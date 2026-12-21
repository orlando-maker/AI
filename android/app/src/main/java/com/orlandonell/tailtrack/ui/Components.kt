package com.orlandonell.tailtrack.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalContext
import com.orlandonell.tailtrack.AppContainer
import com.orlandonell.tailtrack.container
import com.orlandonell.tailtrack.ui.theme.Palette
import com.orlandonell.tailtrack.ui.theme.TailTheme

@Composable
fun rememberContainer(): AppContainer = LocalContext.current.container

/** A card on the paper: solid cream (ink at night) with a hairline edge. */
@Composable
fun TailCard(modifier: Modifier = Modifier, radius: Dp = 16.dp, onClick: (() -> Unit)? = null,
             padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    val c = TailTheme.colors
    val shape = RoundedCornerShape(radius)
    val base = modifier.fillMaxWidth().clip(shape).background(c.card)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
    Box(base.then(Modifier.androidxBorder(c.hairline, shape))) {
        Column(Modifier.padding(padding).fillMaxWidth(), content = content)
    }
}

private fun Modifier.androidxBorder(color: Color, shape: RoundedCornerShape): Modifier =
    this.then(Modifier.border05(color, shape))

private fun Modifier.border05(color: Color, shape: RoundedCornerShape): Modifier =
    this.border(BorderStroke(0.5.dp, color), shape)

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier.padding(start = 4.dp, top = 18.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelSmall, color = TailTheme.colors.secondary)
}

@Composable
fun FooterNote(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall,
        color = TailTheme.colors.secondary)
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val c = TailTheme.colors
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(c.card).padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = c.secondary, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(value, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.ink)
    }
}

/** Translucent stat cell on top of gradient hero cards. */
@Composable
fun GlassTile(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.12f)).padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label.uppercase(), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(value, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White, maxLines = 1)
    }
}

@Composable
fun StatusChip(text: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier.clip(CircleShape).background(color.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color)
    }
}

@Composable
fun ProBadge() {
    Text("PRO", Modifier.clip(RoundedCornerShape(6.dp)).background(Palette.ProGold).padding(horizontal = 6.dp, vertical = 2.dp),
        fontSize = 10.sp, fontWeight = FontWeight.Black, color = Color(0xFF3B2A00), fontFamily = FontFamily.Monospace)
}

/** Linear route progress with a plane marker. */
@Composable
fun RouteProgressBar(progress: Double, modifier: Modifier = Modifier, onDark: Boolean = true) {
    val c = TailTheme.colors
    val p = progress.toFloat().coerceIn(0f, 1f)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().height(22.dp)) {
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp).clip(CircleShape)
            .background((if (onDark) Color.White else c.ink).copy(alpha = 0.22f)))
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth(p).height(4.dp).clip(CircleShape).background(c.accent))
        Icon(Icons.Filled.Flight, null, tint = if (onDark) Color.White else c.accent,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = (maxWidth - 20.dp) * p).size(20.dp)
                .then(Modifier.rotate90()))
    }
}

private fun Modifier.rotate90(): Modifier = this.rotate(90f)

/** Standard sub-screen scaffold with a back button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TailScreen(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {},
               content: @Composable ColumnScope.() -> Unit) {
    val c = TailTheme.colors
    Scaffold(
        containerColor = c.paper,
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.paper, titleContentColor = c.ink),
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            .padding(bottom = 24.dp), content = content)
    }
}

/** A tappable settings-style row inside a card. */
@Composable
fun NavRow(title: String, subtitle: String? = null, icon: ImageVector? = null, trailing: String? = null,
           onClick: () -> Unit) {
    val c = TailTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = c.accent, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, color = c.ink)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.secondary)
        }
        if (trailing != null) Text(trailing, color = c.secondary, style = MaterialTheme.typography.bodyMedium)
        Icon(Icons.Filled.ChevronRight, null, tint = c.tertiary)
    }
}

@Composable
fun KeyValueRow(label: String, value: String, valueColor: Color = TailTheme.colors.ink) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = TailTheme.colors.secondary)
        Text(value, color = valueColor, fontWeight = FontWeight.Medium, textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 240.dp))
    }
}

@Composable
fun Divider0() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(TailTheme.colors.hairline))
}

@Composable
fun EmptyState(icon: ImageVector, title: String, detail: String, action: (@Composable () -> Unit)? = null) {
    val c = TailTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = c.tertiary, modifier = Modifier.size(56.dp))
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = c.ink)
        Spacer(Modifier.height(4.dp))
        Text(detail, color = c.secondary, textAlign = TextAlign.Center)
        if (action != null) { Spacer(Modifier.height(16.dp)); action() }
    }
}
