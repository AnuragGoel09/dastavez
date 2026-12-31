package com.anurag.dastavez.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anurag.dastavez.R
import com.anurag.dastavez.core.classify.VehicleIds
import com.anurag.dastavez.core.stacks.Stack
import com.anurag.dastavez.data.DocumentEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun ScreenHeader(title: String, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 68.dp).padding(start = 20.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (onBack != null) {
            RoundButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurface, onBack)
        }
        Text(
            title, Modifier.weight(1f).padding(start = if (onBack == null) 0.dp else 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
        )
        actions()
    }
}

@Composable
fun RoundButton(icon: ImageVector, label: String, background: Color, tint: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(background).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint) }
}

/** White card with a soft shadow, used for everything that sits on the page. */
@Composable
fun SoftCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    Column(
        modifier.shadow(6.dp, shape, ambientColor = Color(0x33101828), spotColor = Color(0x33101828)).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 18.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))

@Composable
fun Panel(modifier: Modifier = Modifier, color: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    if (color == null) {
        SoftCard(modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    } else {
        Column(
            modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(color).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
        )
    }
}

@Composable
fun IconTile(icon: ImageVector, color: Color, size: Dp = 44.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(color.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(size * 0.5f), tint = color) }
}

/** What the on-phone model is for, in the same words wherever it is offered. */
@Composable
fun RecognitionPitch(end: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(Icons.Outlined.AutoAwesome, MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text("Smarter recognition", style = MaterialTheme.typography.titleMedium)
            Text(
                "AI on your phone helps tell papers apart. One 165 MB download on Wi-Fi, then it works offline.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        end()
    }
}

@Composable
fun CategoryIcon(category: String, size: Dp = 44.dp) = categoryStyle(category).let { IconTile(it.icon, it.color, size) }

@Composable
fun ProgressRing(progress: Float, color: Color) {
    CircularProgressIndicator(
        progress = { progress }, modifier = Modifier.size(36.dp), color = color, strokeWidth = 4.dp, trackColor = color.copy(alpha = 0.16f),
    )
}

/** The first page in miniature. Shows the category icon until it is ready, or when there is no page. */
@Composable
fun PageThumbnail(key: Any, fallback: String, load: suspend () -> Bitmap?) {
    val picture by produceState<Bitmap?>(null, key) { value = load() }
    val shape = RoundedCornerShape(8.dp)
    val bitmap = picture
    if (bitmap == null) {
        Box(Modifier.size(44.dp, 56.dp), contentAlignment = Alignment.Center) { CategoryIcon(fallback) }
    } else {
        Image(
            bitmap.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            modifier = Modifier.size(44.dp, 56.dp).clip(shape).background(Color.White).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        )
    }
}

@Composable
fun DocumentRow(viewModel: MainViewModel, document: DocumentEntity, from: Screen, facts: String = "") {
    SoftCard(Modifier.fillMaxWidth().padding(vertical = 5.dp), onClick = { viewModel.screen = Screen.Viewer(document.id, from) }) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, top = 11.dp, bottom = 11.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            PageThumbnail(document.id, document.category) { viewModel.thumbnail(document) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(document.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val expiry = document.expiryEpochDay
                val stack = viewModel.stackOf(document)
                Text(
                    listOfNotNull(facts.ifBlank { document.category }, expiry?.let(::expiryLabel), stack?.let(::stackLabel)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (expiresSoon(document)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { viewModel.toggleFavourite(document) }) {
                if (document.favourite) Icon(Icons.Filled.Star, "Remove star", tint = Color(0xFFE3A008))
                else Icon(Icons.Outlined.StarBorder, "Add star", tint = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
fun EmptyMessage(title: String, text: String, icon: ImageVector? = null, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Box(Modifier.padding(top = 28.dp, bottom = 10.dp)) { IconTile(icon, MaterialTheme.colorScheme.primary, 76.dp) }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) Button(onAction, Modifier.padding(top = 12.dp), shape = MaterialTheme.shapes.medium) { Text(action) }
    }
}

/** The number plate makes it obvious which vehicle's papers are on screen. */
@Composable
fun NumberPlate(number: String, height: Dp = 34.dp) {
    Row(Modifier.height(height).clip(RoundedCornerShape(height * 0.2f)).background(Color.White)) {
        Box(Modifier.width(height * 0.5f).fillMaxHeight().background(PlateBlue))
        Box(Modifier.fillMaxHeight().padding(horizontal = height * 0.34f), contentAlignment = Alignment.Center) {
            Text(
                if (VehicleIds.isChassis(number)) "NEW" else plateText(number), color = Ink, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp, maxLines = 1,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = (height.value * 0.5f).sp),
            )
        }
    }
}

/** "XX00AB0000" becomes "XX 00 AB 0000". */
fun plateText(number: String): String = if (VehicleIds.isChassis(number)) number else Regex("(?<=[A-Z])(?=[0-9])|(?<=[0-9])(?=[A-Z])").replace(number, " ")

fun stackLabel(stack: Stack): String = listOfNotNull(
    if (stack.copies.isEmpty()) null else "${stack.copies.size + 1} copies",
    if (stack.older.isEmpty()) null else "${stack.older.size} older",
).joinToString(", ")

fun daysLeft(document: DocumentEntity): Long? = document.expiryEpochDay?.let { it - LocalDate.now().toEpochDay() }
fun expiresSoon(document: DocumentEntity): Boolean = daysLeft(document)?.let { it <= 30 } ?: false

fun expiryLabel(epochDay: Long): String {
    val days = epochDay - LocalDate.now().toEpochDay()
    return when {
        days < 0 -> "Expired"
        days == 0L -> "Expires today"
        days == 1L -> "Expires tomorrow"
        days <= 30 -> "Expires in $days days"
        else -> "Valid till " + LocalDate.ofEpochDay(epochDay).format(DateTimeFormatter.ofPattern("d MMM yyyy"))
    }
}

/** The launcher icon, drawn from the same picture so the two always match. */
@Composable
fun AppLogo(size: Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(Brush.linearGradient(listOf(Color(0xFF34497F), Color(0xFF1A2750)))),
        contentAlignment = Alignment.Center,
    ) {
        // The launcher crops a third of the picture away, so it is drawn that much larger here.
        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(size * 1.5f))
    }
}
