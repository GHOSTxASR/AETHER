package app.aether.core.designsystem.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.aether.core.designsystem.theme.Motion
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.aether.core.designsystem.glass.GlassWeight
import app.aether.core.designsystem.glass.LocalGlassBackdrop
import app.aether.core.designsystem.glass.backdrop.Backdrop
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.glass.liquidGlass
import app.aether.core.designsystem.glass.liquidTouch
import app.aether.core.designsystem.glass.rememberLiquidState
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Type

/** A round glass key with one mark. [strong] gives the stronger haptic (play, pause, skip). */
@Composable
fun GlassIconButton(
    glyph: Glyph,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
    iconSize: Dp = 22.dp,
    strong: Boolean = false,
    weight: GlassWeight = GlassWeight.Key,
) {
    val liquid = rememberLiquidState()
    val haptics = LocalHaptics.current
    Box(
        modifier
            .size(size)
            .semantics { contentDescription = label; role = Role.Button }
            .liquidGlass(Corners.Pill, weight, liquid)
            .liquidTouch(liquid, LocalReduceMotion.current) { if (strong) haptics.strong() else haptics.light(); onClick() },
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, size = iconSize) }
}

/** A plain mark with a generous touch target and no glass: for secondary actions. */
@Composable
fun IconAction(glyph: Glyph, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, active: Boolean = true, size: Dp = 22.dp, tint: Color? = null) {
    Box(
        modifier.size(48.dp).semantics { contentDescription = label; role = Role.Button }.clip(Corners.Pill).quietClick(onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(glyph, size = size, color = tint ?: if (active) Ink.White else Ink.Dim) }
}

/** A capsule of glass with words, for permissions and confirmations; [lit] for the one to take. */
@Composable
fun GlassButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, lit: Boolean = false) {
    val liquid = rememberLiquidState()
    val haptics = LocalHaptics.current
    Box(
        modifier
            .height(54.dp)
            .semantics { role = Role.Button }
            .liquidGlass(Corners.Pill, GlassWeight.Key, liquid)
            .then(if (lit) Modifier.litDrop(Corners.Pill) { 1f } else Modifier)
            .liquidTouch(liquid, LocalReduceMotion.current) { haptics.light(); onClick() }
            .padding(horizontal = 30.dp),
        contentAlignment = Alignment.Center,
    ) { Txt(text, Type.LabelLarge, upper = true) }
}

/** How tall the search field is. */
val SearchFieldHeight = 56.dp

/** How far into the field its mark stands, and its words: what's listed under the field lines up with them. */
val SearchFieldMark = 20.dp
val SearchFieldWords = 50.dp

/**
 * The search field (after the reference input): a capsule of the tab bar's glass, refracting
 * [backdrop] when the page gives it one (Discover's drifting covers), a hairline mark, and the words as
 * they're typed. A touch anywhere on it brings the keyboard. The key at its end clears it and keeps the
 * keyboard for what's looked for next; while an answer is on its way ([loading]) the dots stand beside
 * that key, never in its place. Names of songs aren't words to correct, so the keyboard corrects none.
 */
@Composable
fun SearchField(
    text: String,
    onText: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    focusRequester: FocusRequester = remember { FocusRequester() },
    onFocus: (Boolean) -> Unit = {},
    backdrop: Backdrop? = LocalGlassBackdrop.current,
) {
    val liquid = rememberLiquidState()
    val keyboard = LocalSoftwareKeyboardController.current
    // Words put in from outside (a suggestion taken up, an earlier search brought back) leave the cursor at their end.
    var held by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val value = if (held.text == text) held else TextFieldValue(text, TextRange(text.length))
    SideEffect { held = value }
    val busy by animateFloatAsState(if (loading) 1f else 0f, Motion.fluid(0.3f, 1f), label = "loading")
    Row(
        modifier
            .fillMaxWidth()
            .height(SearchFieldHeight)
            .liquidGlass(Corners.Pill, GlassWeight.Key, liquid, backdrop = backdrop)
            .liquidTouch(liquid, LocalReduceMotion.current, childrenFirst = true) {
                focusRequester.requestFocus()
                keyboard?.show()
            }
            .padding(start = SearchFieldMark, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyph.Search, size = 18.dp, color = Ink.Grey)
        Spacer(Modifier.width(SearchFieldWords - SearchFieldMark - 18.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Txt("Songs, artists, albums", Type.Typed, color = Ink.Grey, maxLines = 1)
            BasicTextField(
                value = value,
                onValueChange = {
                    held = it
                    if (it.text != text) onText(it.text)
                },
                singleLine = true,
                textStyle = Type.Typed.copy(color = Ink.White),
                cursorBrush = SolidColor(Ink.White),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Search" }
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocus(it.isFocused) },
            )
        }
        if (busy > 0.01f) GridDots(Modifier.padding(start = 12.dp, end = 2.dp).graphicsLayer { alpha = busy }, size = 14.dp)
        if (text.isNotEmpty()) IconAction(
            Glyph.Close,
            "Clear",
            {
                onText("")
                focusRequester.requestFocus()
                keyboard?.show()
            },
            size = 16.dp,
        )
    }
}

/**
 * A switch, as iOS has them, in black and white: on, a white track with a black knob; off, a dark
 * track with a white one. The knob springs across, and spreads under the finger. In a line that is itself
 * the switch, [onToggle] is null: the line answers, says it's one, and lends the switch its [touch].
 */
@Composable
fun PillToggle(on: Boolean, onToggle: (() -> Unit)?, label: String, modifier: Modifier = Modifier, touch: MutableInteractionSource = remember { MutableInteractionSource() }) {
    val haptics = LocalHaptics.current
    val pressed by touch.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    val across by animateFloatAsState(if (on) 1f else 0f, Motion.fluid(0.34f, 0.8f), label = "toggle")
    val spread by animateFloatAsState(if (pressed) 1f else 0f, Motion.fluid(0.26f, 1f), label = "toggle press")
    Canvas(
        modifier
            .then(
                if (onToggle == null) Modifier else Modifier
                    .semantics { contentDescription = label }
                    .toggleable(value = on, role = Role.Switch, interactionSource = touch, indication = null) {
                        haptics.select()
                        onToggle()
                    },
            )
            .padding(vertical = 8.5.dp)
            .size(ToggleWidth, ToggleHeight),
    ) {
        val inset = 2.dp.toPx()
        val tall = size.height - inset * 2
        val wide = if (reduce) tall else tall + 6.dp.toPx() * spread
        val position = if (reduce) (if (on) 1f else 0f) else across
        val tone = position.coerceIn(0f, 1f)
        drawRoundRect(lerp(ToggleOff, Ink.White, tone), cornerRadius = CornerRadius(size.height / 2f))
        drawRoundRect(
            lerp(Ink.White, Ink.Black, tone),
            topLeft = Offset(inset + (size.width - inset * 2 - wide) * position, inset),
            size = Size(wide, tall),
            cornerRadius = CornerRadius(tall / 2f),
        )
    }
}

private val ToggleWidth = 51.dp
private val ToggleHeight = 31.dp
private val ToggleOff = Color(0xFF39393D)
