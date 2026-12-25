package com.phonecleaner.ai.ui

import android.icu.text.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.phonecleaner.ai.R
import java.util.Calendar
import java.util.Date
import java.util.Locale

val look: Look @Composable @ReadOnlyComposable get() = LocalLook.current

/** Measures shared by every screen. */
object Measure {
    val edge = 20.dp
    val row = 64.dp
    val touch = 48.dp
    val track = 5.dp
    val widest = 640.dp
}

/** A screen that scrolls. Parts that go all the way to the edges leave [edge] at zero. */
@Composable
fun Page(edge: Dp = Measure.edge, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = edge).padding(bottom = 24.dp), content = content)

/** A heading and what belongs to it. A warning gets a track in the warning colour along the side. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, warning: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = look
    Column(
        modifier.fillMaxWidth().padding(top = 24.dp).then(
            if (warning) Modifier.drawBehind {
                val x = Measure.track.toPx() / 2
                drawLine(c.warning, Offset(x, x), Offset(x, size.height - x), Measure.track.toPx(), StrokeCap.Round)
            }.padding(start = 18.dp) else Modifier
        )
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = if (warning) c.warning else c.text)
        content()
    }
}

/** The one thing on a screen that matters most right now. At most one per screen. */
@Composable
fun Sign(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit = {}) {
    val c = look
    Column(
        modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(14.dp)).background(c.line)
            .padding(5.dp).border(2.dp, c.onLine.copy(alpha = .85f), RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        CompositionLocalProvider(LocalContentColor provides c.onLine) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

/** Shows that work is going on, for [Sign]. Null means that nobody knows how long it takes. */
@Composable
fun SignProgress(part: Float? = null) {
    val m = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)
    val on = LocalContentColor.current
    if (part == null) LinearProgressIndicator(m, color = on, trackColor = on.copy(alpha = .3f))
    else LinearProgressIndicator({ part }, m, color = on, trackColor = on.copy(alpha = .3f), drawStopIndicator = {})
}

@Composable
fun BodyText(text: String, modifier: Modifier = Modifier) = Text(text, modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium)

@Composable
fun SmallText(text: String, modifier: Modifier = Modifier, color: Color = look.muted) =
    Text(text, modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = color)

/** Something that stops the user, in the warning colour. */
@Composable
fun WarningText(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = look.warning)

private val ButtonForm = RoundedCornerShape(12.dp)
private val ButtonRoom = PaddingValues(horizontal = 18.dp, vertical = 8.dp)

/** The main thing to do. One per screen. */
@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = look
    Button(
        onClick, modifier.heightIn(min = 52.dp), enabled, ButtonForm, contentPadding = ButtonRoom,
        colors = ButtonDefaults.buttonColors(c.line, c.onLine, c.hairline, c.muted),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

/** Everything else one can do. */
@Composable
fun SideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = look
    OutlinedButton(
        onClick, modifier.heightIn(min = 52.dp), enabled, ButtonForm, contentPadding = ButtonRoom,
        border = BorderStroke(2.dp, if (enabled) c.line else c.hairline),
        colors = ButtonDefaults.outlinedButtonColors(Color.Transparent, c.text, Color.Transparent, c.muted),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = look
    TextButton(
        onClick, modifier.heightIn(min = Measure.touch), enabled, RoundedCornerShape(6.dp), contentPadding = PaddingValues(horizontal = 10.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = c.line, disabledContentColor = c.muted),
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

/** Buttons next to each other, on more lines when they do not fit. */
@Composable
fun Buttons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    FlowRow(modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { content() }

/** A row to press, with a thin line under the text. */
@Composable
fun LineRow(title: String, under: String?, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val c = look
    Row(
        modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = Measure.row)
            .drawBehind { drawLine(c.hairline, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) c.text else c.muted)
            if (under != null) SmallText(under)
        }
    }
}

/** A name with its value on the right, where the figures line up. */
@Composable
fun ValueRow(name: String, value: String, under: String? = null) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f)) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        if (under != null) SmallText(under)
    }
    Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
}

/** A stop on the app's line: a step in something that is done in order. Filled when it is done. */
@Composable
fun Stop(
    title: String, under: String?, done: Boolean, first: Boolean = false, last: Boolean = false, enabled: Boolean = true,
    onClick: (() -> Unit)? = null, below: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = look
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(enabled, role = Role.Button, onClick = onClick) else Modifier).heightIn(min = Measure.row).drawBehind {
            val x = 10.dp.toPx(); val y = 23.dp.toPx(); val track = Measure.track.toPx()
            if (!first) drawLine(c.line, Offset(x, 0f), Offset(x, y), track)
            if (!last) drawLine(c.line, Offset(x, y), Offset(x, size.height), track)
            drawCircle(c.line, 9.dp.toPx(), Offset(x, y))
            if (!done) drawCircle(c.ground, 4.5.dp.toPx(), Offset(x, y))
        }.padding(start = 34.dp)
    ) {
        Column(Modifier.weight(1f).padding(top = 12.dp, bottom = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) c.text else c.muted)
            if (under != null) SmallText(under)
            below?.invoke(this)
        }
    }
}

/** A tick box with a text. The whole row can be pressed. */
@Composable
fun CheckRow(title: String, checked: Boolean, modifier: Modifier = Modifier, under: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox, onValueChange = onChange).heightIn(min = Measure.touch).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Checkbox(checked, null, Modifier.padding(end = 14.dp), enabled)
    Column(Modifier.weight(1f)) {
        Text(title, style = if (under == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall, color = if (enabled) look.text else look.muted)
        if (under != null) SmallText(under)
    }
}

@Composable
fun SwitchRow(title: String, under: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = Measure.row), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (under != null) SmallText(under)
    }
    Switch(
        on, null, Modifier.padding(start = 12.dp),
        colors = SwitchDefaults.colors(uncheckedTrackColor = look.field, uncheckedBorderColor = look.muted, uncheckedThumbColor = look.muted),
    )
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String?, modifier: Modifier = Modifier, singleLine: Boolean = true, minLines: Int = 1,
    hide: VisualTransformation = VisualTransformation.None, keyboard: KeyboardOptions = KeyboardOptions.Default,
) = TextField(
    value, onChange, modifier.fillMaxWidth(), label = label?.let { { Text(it) } }, singleLine = singleLine, minLines = minLines,
    visualTransformation = hide, keyboardOptions = keyboard, shape = RoundedCornerShape(14.dp),
    colors = TextFieldDefaults.colors(
        focusedContainerColor = look.field, unfocusedContainerColor = look.field,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedLabelColor = look.line, unfocusedLabelColor = look.muted,
    ),
)

/** A few short choices next to each other. */
@Composable
fun <T> Choices(all: List<Pair<String, T>>, chosen: T, onChoose: (T) -> Unit) {
    val c = look
    FlowRow(Modifier.fillMaxWidth().padding(top = 10.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for ((name, v) in all) Box(
            Modifier.clip(RoundedCornerShape(6.dp)).then(if (v == chosen) Modifier.background(c.line) else Modifier.border(1.5.dp, c.muted, RoundedCornerShape(6.dp)))
                .selectable(v == chosen, role = Role.RadioButton) { onChoose(v) }.widthIn(min = 56.dp).heightIn(min = Measure.touch).padding(horizontal = 13.dp),
            Alignment.Center,
        ) { Text(name, style = MaterialTheme.typography.labelLarge, color = if (v == chosen) c.onLine else c.text) }
    }
}

/** What stays at the bottom, within reach of the thumb. */
@Composable
fun Bottom(content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxWidth().padding(horizontal = Measure.edge, vertical = 8.dp)) { Column(content = content) }

/** 24 dec 10.17 in Swedish, 24 Dec, 10:17 in English. The year only when it is another one. */
fun formatTime(millis: Long): String = format(millis, "Hm")

fun formatDate(millis: Long): String = format(millis, "")

private fun format(millis: Long, clock: String): String {
    val locale = Locale.getDefault()
    val year = Calendar.getInstance().get(Calendar.YEAR) != Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.YEAR)
    val text = DateFormat.getInstanceForSkeleton((if (year) "yMMMd" else "MMMd") + clock, locale).format(Date(millis))
    return if (locale.language == "sv") text.replace(".", "").replace(':', '.').replace(" kl ", " ") else text
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.getDefault(), "%.1f GB", bytes / 1073741824.0)
    bytes >= 1L shl 20 -> String.format(Locale.getDefault(), "%.0f MB", bytes / 1048576.0)
    else -> String.format(Locale.getDefault(), "%.0f kB", bytes / 1024.0)
}

/** A question that must be answered before anything happens. Without [onNo] there is only one button. */
@Composable
fun AskDialog(title: String, yes: String, onYes: () -> Unit, onNo: (() -> Unit)?, onDismiss: () -> Unit = { onNo?.invoke() }, ready: Boolean = true, content: @Composable ColumnScope.() -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), content = content) },
    confirmButton = { MainButton(yes, onYes, enabled = ready) },
    dismissButton = onNo?.let { { LinkButton(stringResource(R.string.cancel), it) } },
    textContentColor = look.text,
)

/** A command, exactly as it is run. */
@Composable
fun CommandText(text: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) =
    Text(text, modifier, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = color)
