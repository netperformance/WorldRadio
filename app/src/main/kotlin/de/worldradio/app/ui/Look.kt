package de.worldradio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import de.worldradio.app.R

class Colors(
    val dark: Boolean, val sea: Color, val land: Color, val border: Color, val card: Color, val soft: Color,
    val ink: Color, val muted: Color, val line: Color, val strong: Color, val onStrong: Color, val bar: Color,
    val off: Color,
    val red: Color = Color(0xFFC8371F), val redText: Color = red, val blue: Color = Color(0xFF1F6FD6),
)

val Light = Colors(false, Color(0xFFBFDDE6), Color(0xFFF7F5EC), Color(0xFFB9B29A), Color.White, Color(0xFFE4EFF3),
    Color(0xFF12303F), Color(0xFF48626E), Color(0xFFD5E3E8), Color(0xFF12303F), Color.White, Color(0xFF12303F),
    Color(0xFF6F8792))
val Dark = Colors(true, Color(0xFF0B1F2A), Color(0xFF1D4356), Color(0xFF3F6A7F), Color(0xFF12303F), Color(0xFF1E4254),
    Color(0xFFF1F6F8), Color(0xFFA9C3CE), Color(0xFF29505F), Color(0xFFBFDDE6), Color(0xFF12303F), Color(0xFF08171F),
    Color(0xFF5F7883), redText = Color(0xFFFF8A73))

val LocalColors = staticCompositionLocalOf { Light }
val C @Composable get() = LocalColors.current

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun figtree(w: FontWeight) = Font(R.font.figtree, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
val Figtree = FontFamily(figtree(FontWeight.Normal), figtree(FontWeight.Medium), figtree(FontWeight.Bold))

@Composable
fun T(
    text: String, size: Int = 17, modifier: Modifier = Modifier, color: Color = C.ink, bold: Boolean = false, medium: Boolean = false,
    lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Start,
) = BasicText(text, modifier, TextStyle(color = color, fontSize = size.sp, fontFamily = Figtree, textAlign = align,
    lineHeight = (size * if (size > 24) 1.1f else 1.3f).sp,
    fontWeight = if (bold) FontWeight.Bold else if (medium) FontWeight.Medium else FontWeight.Normal),
    maxLines = lines, overflow = TextOverflow.Ellipsis)

/** Strichzeichnungen aus dem Entwurf, Feld 24 x 24. */
enum class Ic(val d: String, val filled: Boolean = false) {
    Search("M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14M16 16l5 5"), Shuffle("M4 7h3l10 10h3M4 17h3l3-3M14 10l3-3h3M18 5l2 2-2 2M18 15l2 2-2 2"),
    Locate("M12 5a7 7 0 1 0 0 14 7 7 0 0 0 0-14M12 2v3M12 19v3M2 12h3M19 12h3M12 10.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3"),
    Plus("M12 5v14M5 12h14"), Minus("M5 12h14"), Left("M15 5l-7 7 7 7"), Right("M9 5l7 7-7 7"), Up("M5 15l7-7 7 7"), Down("M5 9l7 7 7-7"),
    Close("M6 6l12 12M18 6L6 18"), Warn("M12 4L3 20h18zM12 10v4M12 17v.5"), Clock("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16M12 8v4l3 2"),
    Hide("M3 3l18 18M10.6 5.2A10 10 0 0 1 12 5c5 0 8.5 4 10 7a16 16 0 0 1-3 3.9M6.5 6.6C4.3 8 2.8 10.2 2 12c1.5 3 5 7 10 7a10 10 0 0 0 5.4-1.6M9.9 9.9a3 3 0 0 0 4.2 4.2"),
    Add("M4 6h12M4 11h12M4 16h7M18 13v8M14 17h8"),
    Settings("M4 7h10M18 7h2M4 17h2M10 17h10M16 5v4M8 15v4"), Check("M5 12l5 5 9-10"), Mark("M7 4h10v16l-5-4-5 4z"), Marked("M7 4h10v16l-5-4-5 4z", true),
    Music("M9 18V6l10-2v12M9 18a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0M19 16a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0"),
    Map("M9 4L3 6v14l6-2 6 2 6-2V4l-6 2zM9 4v14M15 6v14"), Trash("M5 7h14M10 4h4M7 7l1 13h8l1-13"),
    Play("M8 5l11 7-11 7z", true), Pause("M7 5h4v14H7zM13 5h4v14h-4z", true);

    val path: Path by lazy { PathParser().parsePathString(d).toPath() }
}

@Composable
fun Icon(ic: Ic, size: Dp = 24.dp, color: Color = C.ink, modifier: Modifier = Modifier) = Canvas(modifier.size(size)) {
    scale(this.size.width / 24f, androidx.compose.ui.geometry.Offset.Zero) {
        if (ic.filled) drawPath(ic.path, color)
        if (!ic.filled || ic == Ic.Marked) drawPath(ic.path, color, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

fun Modifier.press(label: String? = null, onClick: () -> Unit) =
    (if (label != null) semantics { contentDescription = label } else this).clickable(role = Role.Button, onClick = onClick)

val R14 = RoundedCornerShape(14.dp)

@Composable
fun IconButton(ic: Ic, label: String, modifier: Modifier = Modifier, size: Dp = 48.dp, bg: Color = Color.Transparent, fg: Color = C.ink, icon: Dp = 24.dp, onClick: () -> Unit) =
    Box(modifier.size(size).clip(R14).background(bg).press(label, onClick), Alignment.Center) { Icon(ic, icon, fg) }

@Composable
fun WideButton(text: String, modifier: Modifier = Modifier, bg: Color = C.soft, fg: Color = C.ink, icon: Ic? = null, height: Dp = 52.dp, bold: Boolean = false, onClick: () -> Unit) =
    Row(modifier.heightIn(min = height).clip(R14).background(bg).press(null, onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, 22.dp, fg)
        T(text, 17, color = fg, medium = !bold, bold = bold, lines = 2, align = TextAlign.Center)
    }

@Composable
fun PlayDot(on: Boolean, active: Boolean, name: String, size: Dp = 38.dp, onClick: () -> Unit) =
    Box(Modifier.size(maxOf(size, 48.dp)).clip(CircleShape).press((stringResource(if (on) R.string.pause else R.string.play)) + ", " + name, onClick), Alignment.Center) {
        Box(Modifier.size(size).clip(CircleShape).background(if (active) C.red else C.soft), Alignment.Center) {
            Icon(if (on) Ic.Pause else Ic.Play, size * 0.45f, if (active) Color.White else C.ink)
        }
    }

@Composable
fun Choice(options: List<String>, selected: Int, modifier: Modifier = Modifier, bg: Color = C.soft, onPick: (Int) -> Unit) =
    Row(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        // Bei großer Schrift zählt das längste Wort, sonst würden Wörter mitten durchgetrennt.
        val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.1f
        options.forEachIndexed { i, o ->
            Box(Modifier.weight(if (large) o.split(" ").maxOf { it.length }.coerceAtLeast(o.length / 2) + 2f else o.length.coerceAtLeast(6) + 3f).heightIn(min = 46.dp).clip(R14).background(if (i == selected) C.strong else bg)
                .selectable(i == selected, role = Role.RadioButton) { onPick(i) }.padding(horizontal = 6.dp, vertical = 4.dp), Alignment.Center) {
                T(o, 16, color = if (i == selected) C.onStrong else C.ink, medium = true, lines = 2, align = TextAlign.Center)
            }
        }
    }

@Composable
fun Toggle(title: String, sub: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(title, 17, bold = true); T(sub, 15, color = C.muted) }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(52.dp, 32.dp).clip(CircleShape).background(if (on) C.red else C.off).padding(4.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(24.dp).background(Color.White, CircleShape))
        }
    }

@Composable
fun CheckBox(on: Boolean) = Box(Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).then(
    if (on) Modifier.background(C.red) else Modifier.border(2.dp, C.off, RoundedCornerShape(8.dp))), Alignment.Center) { if (on) Icon(Ic.Check, 20.dp, Color.White) }

@Composable
fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, icon: Ic? = Ic.Search, bg: Color = C.card, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val keys = LocalSoftwareKeyboardController.current
    BasicTextField(value, onChange, modifier.semantics { contentDescription = hint }, singleLine = true,
        textStyle = TextStyle(color = C.ink, fontSize = 17.sp, fontFamily = Figtree), cursorBrush = SolidColor(C.red),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { keys?.hide(); onDone() }) { inner ->
        Row(Modifier.heightIn(min = 52.dp).clip(R14).background(bg).padding(start = 16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            if (icon != null) Icon(icon, 22.dp, C.muted)
            Box(Modifier.weight(1f)) { if (value.isEmpty()) T(hint, 17, color = C.muted, lines = 1); inner() }
            if (value.isNotEmpty() && icon != null) IconButton(Ic.Close, stringResource(R.string.close), icon = 20.dp) { onChange("") } else Spacer(Modifier.width(4.dp))
        }
    }
}

/** Kopf auf Meeresblau, darunter die weiße Fläche mit runden Ecken. */
@Composable
fun Page(title: String, sub: String? = null, onBack: (() -> Unit)? = null, action: @Composable RowScope.() -> Unit = {}, head: @Composable ColumnScope.() -> Unit = {}, body: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxSize().background(C.sea).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 14.dp).defaultMinSize(minHeight = 52.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            if (onBack != null) IconButton(Ic.Left, stringResource(R.string.back), size = 52.dp, bg = C.card, onClick = onBack)
            Column(Modifier.weight(1f)) {
                T(title, 27, Modifier.semantics { heading() }, bold = true, lines = 2)
                if (sub != null) T(sub, 16, color = C.muted, lines = 1)
            }
            action()
        }
        head()
        Column(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card), content = body)
    }

@Composable
fun Heading(text: String) = T(text, 17, Modifier.padding(top = 20.dp, bottom = 10.dp).semantics { heading() }, bold = true)

/** Blatt von unten über abgedunkeltem Hintergrund. */
@Composable
fun Sheet(onClose: () -> Unit, body: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize().background(Color(0x9912303F)).press(stringResource(R.string.close), onClose), Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().imePadding().padding(top = 60.dp).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(C.card)
            .clickable(null, null, onClick = {}).navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp, 24.dp, 20.dp, 18.dp), content = body)
    }

@Composable
fun Question(title: String, text: String, yes: String, onNo: () -> Unit, onYes: () -> Unit) =
    Box(Modifier.fillMaxSize().background(Color(0x9912303F)).press(stringResource(R.string.cancel), onNo).padding(24.dp), Alignment.Center) {
        Column(Modifier.clip(RoundedCornerShape(24.dp)).background(C.card).clickable(null, null, onClick = {}).padding(20.dp)) {
            T(title, 24, bold = true, lines = 4)
            T(text, 16, Modifier.padding(top = 8.dp, bottom = 20.dp), color = C.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WideButton(stringResource(R.string.cancel), Modifier.weight(1f), onClick = onNo)
                WideButton(yes, Modifier.weight(1f), bg = C.red, fg = Color.White, bold = true, onClick = onYes)
            }
        }
    }
