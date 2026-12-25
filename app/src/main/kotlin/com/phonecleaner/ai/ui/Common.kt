package com.phonecleaner.ai.ui

import android.icu.text.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.phonecleaner.ai.R
import java.util.Calendar
import java.util.Date
import java.util.Locale

val look: Look @Composable @ReadOnlyComposable get() = LocalLook.current

/** Measures shared by every screen. */
object Measure {
    /** From the edge of the screen to a card or a group of rows. */
    val edge = 12.dp
    /** From there to what is written in it. Text that stands directly on the background lines up with it. */
    val inside = 16.dp
    val row = 64.dp
    val touch = 48.dp
    val corner = 24.dp
    /** Between rows that belong together. */
    val inner = 6.dp
    val widest = 640.dp
}
private val Card = RoundedCornerShape(Measure.corner)
private val Pill = RoundedCornerShape(50)

/** What a part stands in decides whether it needs its own background and room. */
private enum class Place { PAGE, CARD, GROUP }
private val LocalPlace = compositionLocalOf { Place.PAGE }
/** Text directly on the page is moved in to line up with what stands in the cards. */
private val textInset: Dp @Composable @ReadOnlyComposable get() = if (LocalPlace.current == Place.CARD) 0.dp else Measure.inside

/** Says that what follows does not stand on the bare page, for parts that draw their own card. */
@Composable
fun InCard(content: @Composable () -> Unit) = CompositionLocalProvider(LocalPlace provides Place.CARD, content = content)

/** A screen that scrolls. */
@Composable
fun Page(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Measure.edge).padding(bottom = 28.dp), content = content)

/** Pressing shrinks it a little and is felt in the finger. */
@Composable
fun Modifier.press(shape: Shape, background: Brush? = null, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .97f else 1f, label = "press")
    val haptic = LocalHapticFeedback.current
    return graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape).then(if (background != null) Modifier.background(background) else Modifier)
        .clickable(source, LocalIndication.current, enabled, role = role) { haptic.performHapticFeedback(HapticFeedbackType.ContextClick); onClick() }
}

/** A heading above a card or a group. */
@Composable
fun Heading(title: String, modifier: Modifier = Modifier, color: Color = look.text) =
    Text(title, modifier.padding(start = Measure.inside, end = Measure.inside, top = 26.dp, bottom = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = color)

/** A heading and a card with what belongs to it. A warning says so with an icon and its own colour. */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, warning: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth()) {
    val c = look
    if (warning) Row(Modifier.padding(start = Measure.inside, end = Measure.inside, top = 26.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Symbol.WARNING, size = 22.dp, color = c.warning)
        Text(title, Modifier.padding(start = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = c.warning)
    } else Heading(title)
    Column(
        Modifier.fillMaxWidth().clip(Card).background(if (warning) lerp(c.field, c.warning, if (c.dark) .12f else .08f) else c.field).padding(start = Measure.inside, end = Measure.inside, top = 8.dp, bottom = 16.dp),
    ) { InCard { content() } }
}

/** Rows that belong together: one plate each, with a narrow gap, and round corners around them all. */
@Composable
fun Group(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth()) {
    if (title != null) Heading(title)
    Column(Modifier.fillMaxWidth().clip(Card), Arrangement.spacedBy(2.dp)) { CompositionLocalProvider(LocalPlace provides Place.GROUP) { content() } }
}

/** The plate under one row in a long list. The corners follow where in its group the row stands. */
@Composable
fun Modifier.plate(first: Boolean, last: Boolean): Modifier {
    val top = if (first) Measure.corner else Measure.inner; val bottom = if (last) Measure.corner else Measure.inner
    return padding(horizontal = Measure.edge).padding(bottom = if (last) 0.dp else 2.dp).clip(RoundedCornerShape(top, top, bottom, bottom)).background(look.field)
}

/** Background and room for a row, depending on what it stands in. */
@Composable
private fun Modifier.row(): Modifier = if (LocalPlace.current == Place.GROUP) clip(RoundedCornerShape(Measure.inner)).background(look.field) else this
private val rowRoom: Dp @Composable @ReadOnlyComposable get() = if (LocalPlace.current == Place.GROUP) 14.dp else 0.dp

enum class Mood { NORMAL, GOOD, WARNING }
private val Mood.colors: Pair<Color, Color> @Composable @ReadOnlyComposable get() = when (this) {
    Mood.NORMAL -> look.signTop to look.signBottom
    Mood.GOOD -> Color(0xFF1F7F4C) to Color(0xFF073D2C)
    Mood.WARNING -> Color(0xFFA0590A) to Color(0xFF5F2B00)
}

/** The one thing on a screen that matters most right now. At most one per screen. */
@Composable
fun Sign(title: String?, modifier: Modifier = Modifier, symbol: Symbol? = null, mood: Mood = Mood.NORMAL, content: @Composable ColumnScope.() -> Unit = {}) {
    val (top, bottom) = mood.colors
    Column(
        modifier.fillMaxWidth().padding(top = 8.dp).clip(Card).drawBehind {
            drawRect(Brush.linearGradient(listOf(top, bottom), Offset.Zero, Offset(size.width, size.height * 1.4f)))
            // Two panes of glass in the corner, like the layers in the icon.
            val r = 74.dp.toPx()
            drawCircle(Color.White.copy(alpha = .06f), r, Offset(size.width - r * .35f, size.height - r * .1f))
            drawCircle(Color.White.copy(alpha = .06f), r * .62f, Offset(size.width - r * 1.05f, size.height + r * .12f))
        }.animateContentSize().padding(20.dp, 18.dp)
    ) {
        CompositionLocalProvider(LocalLook provides look.sign(), LocalContentColor provides Color.White, LocalPlace provides Place.CARD) {
            if (title != null) Row(verticalAlignment = Alignment.CenterVertically) {
                if (symbol != null) Icon(symbol, Modifier.padding(end = 12.dp), 26.dp)
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            }
            content()
        }
    }
}

/** How much of something is used. Says its share to the screen reader, so a text next to it must say what it is. */
@Composable
fun Meter(part: Float, modifier: Modifier = Modifier, color: Color = look.line) {
    val track = look.high
    val now by animateFloatAsState(part.coerceIn(0f, 1f), label = "meter")
    Canvas(modifier.fillMaxWidth().height(10.dp).semantics { progressBarRangeInfo = ProgressBarRangeInfo(part.coerceIn(0f, 1f), 0f..1f) }) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(track, cornerRadius = round)
        if (now > 0f) drawRoundRect(color, size = Size((size.width * now).coerceAtLeast(size.height), size.height), cornerRadius = round)
    }
}

/** Shows that work is going on. Null means that nobody knows how long it takes. */
@Composable
fun SignProgress(part: Float? = null) {
    val m = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)
    if (part != null) Meter(part, m)
    else androidx.compose.material3.LinearProgressIndicator(m.height(6.dp).clip(Pill), color = look.line, trackColor = look.high)
}

@Composable
fun BodyText(text: String, modifier: Modifier = Modifier, color: Color = look.text) = Text(text, modifier.padding(horizontal = textInset).padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = color)

/** What a screen is for, at the top of it. */
@Composable
fun Lead(text: String, modifier: Modifier = Modifier) = BodyText(text, modifier.padding(bottom = 4.dp), look.muted)

@Composable
fun SmallText(text: String, modifier: Modifier = Modifier, color: Color = look.muted) =
    Text(text, modifier.padding(horizontal = textInset).padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = color)

/** Something that stops the user. */
@Composable
fun WarningText(text: String, modifier: Modifier = Modifier) {
    val c = look
    Row(
        modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(if (c.onSign) c.field else lerp(c.field, c.warning, if (c.dark) .14f else .1f))
            .semantics { liveRegion = LiveRegionMode.Polite }.padding(14.dp, 12.dp),
        Arrangement.spacedBy(12.dp),
    ) {
        Icon(Symbol.WARNING, size = 22.dp, color = c.warning)
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = c.text)
    }
}

/** Something that has been done, with a way back when there is one. */
@Composable
fun DoneText(text: String, modifier: Modifier = Modifier, undo: String? = null, onUndo: () -> Unit = {}) {
    val c = look
    Row(
        modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(14.dp)).background(lerp(c.field, c.good, if (c.dark) .14f else .1f))
            .semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 52.dp).padding(start = 14.dp, end = 4.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(Symbol.CHECK, size = 22.dp, color = c.good)
        Text(text, Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.titleSmall, color = c.text)
        if (undo != null) LinkButton(undo, onUndo)
    }
}

/** The main thing to do. One per screen. */
@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, symbol: Symbol? = null) {
    val c = look
    val color = if (!enabled) c.muted else if (c.onSign) c.onLine else Color.White
    val brush = when {
        !enabled -> SolidColor(c.high)
        c.onSign -> SolidColor(Color.White)
        else -> Brush.linearGradient(listOf(c.signTop, c.signBottom), Offset.Zero, Offset(900f, 220f))
    }
    ButtonRow(text, symbol, color, color, modifier.heightIn(min = 54.dp).press(Pill, brush, enabled, onClick = onClick))
}

/** Everything else one can do. */
@Composable
fun SideButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, symbol: Symbol? = null) {
    val c = look
    ButtonRow(text, symbol, if (enabled) c.text else c.muted, if (enabled) c.line else c.muted, modifier.heightIn(min = Measure.touch).press(Pill, SolidColor(c.high), enabled, onClick = onClick))
}

@Composable
private fun ButtonRow(text: String, symbol: Symbol?, color: Color, symbolColor: Color, modifier: Modifier) =
    Row(modifier.padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (symbol != null) Icon(symbol, size = 20.dp, color = symbolColor)
        Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge, color = color, textAlign = TextAlign.Center)
    }

@Composable
fun LinkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = look
    Box(modifier.press(Pill, null, enabled, onClick = onClick).heightIn(min = Measure.touch).padding(horizontal = 14.dp), Alignment.Center) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = if (enabled) c.line else c.muted)
    }
}

/** An icon alone. [name] is what the screen reader says. */
@Composable
fun IconButton(symbol: Symbol, name: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = look.text) =
    Box(modifier.size(Measure.touch).press(CircleShape, null, enabled, onClick = onClick).semantics { contentDescription = name }, Alignment.Center) { Icon(symbol, size = 22.dp, color = if (enabled) color else look.muted) }

/** Buttons next to each other, on more lines when they do not fit. */
@Composable
fun Buttons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    FlowRow(modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { content() }

/** The icon in front of a row, on a square in a light shade of its colour. */
@Composable
fun SymbolPlate(symbol: Symbol, modifier: Modifier = Modifier, color: Color = look.line, size: Dp = 40.dp) =
    Box(modifier.size(size).clip(RoundedCornerShape(size * .3f)).background(color.copy(alpha = if (look.onSign) .18f else .14f)), Alignment.Center) { Icon(symbol, size = size * .52f, color = color) }

/** A row to press. The arrow says that it opens something. */
@Composable
fun LineRow(
    title: String, under: String?, modifier: Modifier = Modifier, symbol: Symbol? = null, value: String? = null, enabled: Boolean = true, color: Color = look.line, arrow: Boolean = true, onClick: () -> Unit,
) {
    val c = look
    Row(
        modifier.fillMaxWidth().row().clickable(enabled, role = Role.Button, onClick = onClick).heightIn(min = Measure.row).padding(horizontal = rowRoom, vertical = 10.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        // With large text the value goes under the name, so that no word has to be cut in two.
        val large = LocalDensity.current.fontScale > 1.3f && under != null
        if (symbol != null) SymbolPlate(symbol, color = if (enabled) color else c.muted)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) c.text else c.muted)
            if (under != null) RowText(if (value != null && large) "$under · $value" else under)
        }
        if (value != null && !large) Text(value, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = c.muted)
        if (arrow && enabled) Icon(Symbol.CHEVRON, size = 18.dp, color = c.muted)
    }
}

/** The small text under a row's name. */
@Composable
fun RowText(text: String, color: Color = look.muted, lines: Int = Int.MAX_VALUE) =
    Text(text, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = color, maxLines = lines, overflow = TextOverflow.Ellipsis)

/** A name with its value on the right, where the figures line up. [part] draws how big it is compared with the others. */
@Composable
fun ValueRow(name: String, value: String, under: String? = null, part: Float? = null) = Column(Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) { }) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            if (under != null) RowText(under)
        }
        Text(value, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
    }
    if (part != null) Meter(part, Modifier.padding(top = 6.dp).height(5.dp).clearAndSetSemantics { })
}

/** A step in something that is done in order: its number, or a tick when it is done. */
@Composable
fun Step(number: Int, title: String, under: String?, done: Boolean, enabled: Boolean = true, onClick: (() -> Unit)? = null, below: (@Composable ColumnScope.() -> Unit)? = null) {
    val c = look
    val color = if (done) c.good else if (enabled) c.line else c.muted
    val ready = stringResource(R.string.control_done)
    Row(
        Modifier.fillMaxWidth().row().then(if (onClick != null) Modifier.clickable(enabled, role = Role.Button, onClick = onClick) else Modifier).heightIn(min = Measure.row).padding(horizontal = rowRoom, vertical = 12.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(color.copy(alpha = .14f)).clearAndSetSemantics { contentDescription = if (done) ready else "$number" }, Alignment.Center) {
            if (done) Icon(Symbol.CHECK, size = 22.dp, color = color)
            else Text("$number", style = MaterialTheme.typography.titleLarge, color = color)
        }
        Column(Modifier.weight(1f).align(Alignment.CenterVertically)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) c.text else c.muted)
            if (under != null) RowText(under)
            if (below != null) InCard { below() }
        }
        if (onClick != null && enabled) Icon(Symbol.CHEVRON, Modifier.align(Alignment.CenterVertically), 18.dp, c.muted)
    }
}

/** The ring that is filled when something is chosen. Only drawn: the row around it is what one presses. */
@Composable
fun Tick(checked: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val c = look
    val on = if (enabled) c.line else c.muted
    Box(modifier.size(26.dp).clip(CircleShape).then(if (checked) Modifier.background(on) else Modifier.border(2.dp, if (enabled) c.muted else c.hairline, CircleShape)), Alignment.Center) {
        if (checked) Icon(Symbol.CHECK, size = 17.dp, color = if (enabled) c.onLine else c.field)
    }
}

/** A tick with a text. The whole row can be pressed. */
@Composable
fun CheckRow(title: String, checked: Boolean, modifier: Modifier = Modifier, under: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    modifier.fillMaxWidth().row().toggleable(checked, enabled, Role.Checkbox, onValueChange = onChange).heightIn(min = 52.dp).padding(horizontal = rowRoom, vertical = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Tick(checked, enabled = enabled)
    Column(Modifier.weight(1f)) {
        Text(title, style = if (under == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall, color = if (enabled) look.text else look.muted)
        if (under != null) RowText(under)
    }
}

@Composable
fun SwitchRow(title: String, under: String?, on: Boolean, symbol: Symbol? = null, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().row().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = Measure.row).padding(horizontal = rowRoom, vertical = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    if (symbol != null) SymbolPlate(symbol)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (under != null) RowText(under)
    }
    Switch(on, null, colors = SwitchDefaults.colors(uncheckedTrackColor = look.high, uncheckedBorderColor = look.muted, uncheckedThumbColor = look.muted))
}

/** One of several, where only one can be chosen. */
@Composable
fun ChoiceRow(title: String, under: String?, chosen: Boolean, onChoose: () -> Unit) = Row(
    Modifier.fillMaxWidth().row().selectable(chosen, role = Role.RadioButton, onClick = onChoose).heightIn(min = Measure.row).padding(horizontal = rowRoom, vertical = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Tick(chosen)
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (under != null) RowText(under)
    }
}

/** A row that shows more when it is pressed. */
@Composable
fun MoreRow(title: String, under: String? = null, symbol: Symbol? = null, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(startOpen) { mutableStateOf(startOpen) }
    val state = stringResource(if (open) R.string.shown else R.string.hidden)
    Column(Modifier.fillMaxWidth().row().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.semantics { stateDescription = state }.heightIn(min = Measure.row).padding(horizontal = rowRoom, vertical = 10.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            if (symbol != null) SymbolPlate(symbol)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (under != null) RowText(under)
            }
            Icon(if (open) Symbol.UP else Symbol.DOWN, size = 20.dp, color = look.muted)
        }
        if (open) Column(Modifier.padding(start = rowRoom, end = rowRoom, bottom = 16.dp)) { InCard { content() } }
    }
}

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String?, modifier: Modifier = Modifier, singleLine: Boolean = true, minLines: Int = 1,
    hide: VisualTransformation = VisualTransformation.None, keyboard: KeyboardOptions = KeyboardOptions.Default, symbol: Symbol? = null,
) {
    val back = if (LocalPlace.current == Place.CARD) look.high else look.field
    TextField(
        value, onChange, modifier.fillMaxWidth(), label = label?.let { { Text(it) } }, singleLine = singleLine, minLines = minLines,
        leadingIcon = symbol?.let { { Icon(it, size = 22.dp, color = look.line) } },
        visualTransformation = hide, keyboardOptions = keyboard, shape = RoundedCornerShape(if (singleLine) 27.dp else 20.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = back, unfocusedContainerColor = back,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, focusedLabelColor = look.line, unfocusedLabelColor = look.muted,
        ),
    )
}

/** A few short choices next to each other. */
@Composable
fun <T> Choices(all: List<Pair<String, T>>, chosen: T, modifier: Modifier = Modifier, onChoose: (T) -> Unit) {
    val c = look
    FlowRow(modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        for ((name, v) in all) Row(
            Modifier.clip(Pill).background(if (v == chosen) lerp(c.field, c.line, .24f) else if (LocalPlace.current == Place.CARD) c.high else c.field)
                .then(if (v == chosen) Modifier.border(1.5.dp, c.line, Pill) else Modifier)
                .selectable(v == chosen, role = Role.RadioButton) { onChoose(v) }.widthIn(min = 56.dp).heightIn(min = Measure.touch).padding(horizontal = 16.dp),
            Arrangement.Center, Alignment.CenterVertically,
        ) { Text(name, style = MaterialTheme.typography.labelLarge, color = c.text) }
    }
}

/** What stays at the bottom, within reach of the thumb. */
@Composable
fun Bottom(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = Measure.edge, vertical = 8.dp), content = content)

/** What is shown where there would otherwise be nothing. */
@Composable
fun Empty(symbol: Symbol, text: String, modifier: Modifier = Modifier) = Column(modifier.fillMaxWidth().padding(32.dp, 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    SymbolPlate(symbol, size = 64.dp)
    Text(text, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium, color = look.muted, textAlign = TextAlign.Center)
}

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
fun AskDialog(
    title: String, yes: String, onYes: () -> Unit, onNo: (() -> Unit)?, onDismiss: () -> Unit = { onNo?.invoke() }, ready: Boolean = true, symbol: Symbol? = null, color: Color = look.line,
    content: @Composable ColumnScope.() -> Unit,
) = AlertDialog(
    onDismissRequest = onDismiss,
    icon = symbol?.let { { SymbolPlate(it, color = color, size = 52.dp) } },
    title = { Text(title, Modifier.fillMaxWidth(), textAlign = if (symbol != null) TextAlign.Center else TextAlign.Start) },
    text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) { InCard { content() } } },
    confirmButton = { MainButton(yes, onYes, enabled = ready) },
    dismissButton = onNo?.let { { LinkButton(stringResource(R.string.cancel), it) } },
    textContentColor = look.text,
)

/** A command, exactly as it is run. */
@Composable
fun CommandText(text: String, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) =
    Text(text, modifier, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = color)

/** Figures that line up under each other. */
val TextStyle.figures get() = copy(fontFeatureSettings = "tnum, liga 0, calt 0")
