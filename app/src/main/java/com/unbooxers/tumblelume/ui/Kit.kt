package com.unbooxers.tumblelume.ui

import android.provider.Settings as SystemSettings
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.unbooxers.tumblelume.R
import com.unbooxers.tumblelume.audio.Sound
import kotlin.math.*

object Ink {
    val night = Color(0xFF1C2056); val deep = Color(0xFF2E3486); val plum = Color(0xFF5B45B5); val text = Color(0xFF3B2A63)
    val cream = Color(0xFFFFF7E6); val sand = Color(0xFFF3E2C0); val honey = Color(0xFFFFC53D); val honeyDark = Color(0xFFC97A10)
    val coral = Color(0xFFFF6F79); val mint = Color(0xFF4CCB6A); val sky = Color(0xFF4FA8FF); val grey = Color(0xFF8C88B0)
}
enum class Tone(val top: Color, val face: Color, val lip: Color) {
    GREEN(Color(0xFF6FE070), Color(0xFF27A348), Color(0xFF12602A)),
    HONEY(Color(0xFFFFD765), Color(0xFFF5A623), Color(0xFFB96A08)),
    CORAL(Color(0xFFFF8E92), Color(0xFFD83A52), Color(0xFF98203A)),
    PLUM(Color(0xFF8E74F0), Color(0xFF5B45B5), Color(0xFF3A2A85)),
    GREY(Color(0xFFB9B6D2), Color(0xFF726E98), Color(0xFF4E4A72)),
}

val LocalSound = staticCompositionLocalOf<Sound?> { null }
/** True when the setting in the game, or animations-off in Android, asks for less movement. */
val LocalCalm = compositionLocalOf { false }

@Composable fun systemAnimationsOff(): Boolean {
    val c = LocalContext.current
    return remember { SystemSettings.Global.getFloat(c.contentResolver, SystemSettings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

@Composable fun GameTheme(content: @Composable () -> Unit) {
    val base = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, color = Ink.text)
    MaterialTheme(colorScheme = lightColorScheme(primary = Ink.plum, surface = Ink.cream, onSurface = Ink.text, secondary = Ink.honey)) {
        CompositionLocalProvider(LocalTextStyle provides base, content = content)
    }
}

private val pop = Shadow(Color(0x99160A33), Offset(0f, 4f), 6f)
@Composable fun Title(text: String, size: TextUnit = 24.sp, color: Color = Color.White, modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = color, fontSize = size, lineHeight = size * 1.15f, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = lines,
        style = LocalTextStyle.current.copy(shadow = if (color == Ink.text) null else pop))
@Composable fun Body(text: String, modifier: Modifier = Modifier, size: TextUnit = 16.sp, color: Color = Ink.text, align: TextAlign = TextAlign.Center) =
    Text(text, modifier, color = color, fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.SemiBold, textAlign = align)

@Composable fun Art(@DrawableRes id: Int, size: Dp, modifier: Modifier = Modifier, label: String? = null) =
    Image(painterResource(id), label, modifier.size(size))

/** Looks up a drawable named by data (chapter props, lessons). Names are kept by res/raw/keep.xml. */
@Composable fun artId(name: String): Int { val c = LocalContext.current; return remember(name) { c.resources.getIdentifier(name, "drawable", c.packageName) } }

/** Ignores a second tap that lands within 350 ms, so nothing is bought or spent twice. */
@Composable fun rememberGuard(action: () -> Unit): () -> Unit {
    val current by rememberUpdatedState(action)
    return remember { var last = 0L; { val now = System.nanoTime() / 1_000_000; if (now - last > 350) { last = now; current() } } }
}

@Composable fun Chunky(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.GREEN, icon: Int? = null, enabled: Boolean = true, size: TextUnit = 19.sp, onClick: () -> Unit) {
    val sound = LocalSound.current
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val y by animateFloatAsState(if (down) 1f else 0f, spring(.5f, 900f), label = "press")
    val click = rememberGuard { sound?.play("tap"); onClick() }
    val t = if (enabled) tone else Tone.GREY
    Box(modifier.defaultMinSize(minHeight = 54.dp, minWidth = 64.dp)
        .graphicsLayer { scaleX = 1 - .03f * y; scaleY = 1 - .03f * y }
        .drawBehind { chunk(t, y * 4.dp.toPx(), CornerRadius(18.dp.toPx())) }
        .clickable(src, null, enabled, role = Role.Button, onClick = click)
        .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 14.dp)
        .offset { IntOffset(0, (y * 4.dp.toPx()).roundToInt()) }, contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Art(icon, 28.dp)
            Title(text, size)
        }
    }
}

private fun DrawScope.chunk(t: Tone, press: Float, r: CornerRadius) {
    val lip = 6.dp.toPx()
    drawRoundRect(Color(0x40120A33), Offset(0f, 4.dp.toPx()), size, r)
    drawRoundRect(t.lip, size = size, cornerRadius = r)
    val face = Size(size.width, size.height - lip); val o = Offset(0f, press)
    drawRoundRect(Brush.verticalGradient(listOf(t.top, t.face), o.y, o.y + face.height), o, face, r)
    drawRoundRect(Brush.verticalGradient(listOf(Color(0x73FFFFFF), Color(0x0FFFFFFF)), o.y, o.y + face.height * .5f),
        o + Offset(5.dp.toPx(), 3.dp.toPx()), Size(face.width - 10.dp.toPx(), face.height * .42f), CornerRadius(r.x * .75f))
}

@Composable fun RoundIcon(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, size: Dp = 52.dp, tone: Tone = Tone.PLUM, badge: String? = null, onClick: () -> Unit) {
    val sound = LocalSound.current
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) .9f else 1f, spring(.4f, 800f), label = "press")
    val click = rememberGuard { sound?.play("tap"); onClick() }
    Box(modifier.size(size).graphicsLayer { scaleX = s; scaleY = s }) {
        Box(Modifier.fillMaxSize().drawBehind { chunk(tone, 0f, CornerRadius(this.size.width * .34f)) }
            .clickable(src, null, role = Role.Button, onClick = click).semantics { contentDescription = if (badge != null) "$label, $badge" else label }, contentAlignment = Alignment.Center) {
            Art(icon, size * .62f, Modifier.offset(y = (-2).dp))
        }
        if (badge != null) Box(Modifier.align(Alignment.TopEnd).offset(6.dp, (-6).dp).clip(CircleShape).background(Ink.coral).border(2.dp, Color.White, CircleShape)
            .defaultMinSize(22.dp, 22.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
            Text(badge, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, modifier = Modifier.clearAndSetSemantics { })
        }
    }
}

@Composable fun Pill(@DrawableRes icon: Int, value: Int, label: String, modifier: Modifier = Modifier) {
    val shown by animateIntAsState(value, tween(if (LocalCalm.current) 0 else 700), label = "count")
    Row(modifier.clearAndSetSemantics { contentDescription = "$value $label" }.clip(CircleShape).background(Color(0xCC1C2056)).border(2.dp, Color(0x66FFFFFF), CircleShape)
        .padding(start = 4.dp, end = 14.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Art(icon, 32.dp); Spacer(Modifier.width(6.dp))
        Text("$shown", color = Color.White, fontWeight = FontWeight.Black, fontSize = 18.sp)
    }
}

/** The one panel style used by every popup and card: cream inside, honey rim, ribbon heading. */
@Composable fun Panel(title: String?, modifier: Modifier = Modifier, tone: Tone = Tone.PLUM, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier) {
        Column(Modifier.padding(top = if (title != null) 24.dp else 0.dp).fillMaxWidth()
            .drawBehind {
                val r = 30.dp.toPx()
                drawRoundRect(Color(0x55100830), Offset(0f, 8.dp.toPx()), size, CornerRadius(r))
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFFFE08A), Ink.honey, Ink.honeyDark)), size = size, cornerRadius = CornerRadius(r))
                val i = 5.dp.toPx()
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFFFFDF6), Ink.cream, Ink.sand)), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(r - i))
            }
            .padding(start = 22.dp, end = 22.dp, top = if (title != null) 40.dp else 22.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        if (title != null) Ribbon(title, Modifier.align(Alignment.TopCenter), tone)
    }
}

@Composable fun Ribbon(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.PLUM) =
    Box(modifier.drawBehind {
        val e = 22.dp.toPx(); val d = 9.dp.toPx(); val h = size.height
        for (s in listOf(-1f, 1f)) {
            val x0 = if (s < 0) 0f else size.width
            val tail = Path().apply { moveTo(x0 - s * 8, d); lineTo(x0 + s * e, d); lineTo(x0 + s * e * .5f, d + h / 2); lineTo(x0 + s * e, d + h); lineTo(x0 - s * 8, d + h); close() }
            drawPath(tail, tone.lip)
        }
        chunk(tone, 0f, CornerRadius(14.dp.toPx()))
    }.padding(horizontal = 26.dp, vertical = 10.dp).semantics { heading() }, contentAlignment = Alignment.Center) { Title(text, 21.sp, modifier = Modifier.padding(bottom = 4.dp)) }

/** Full-screen popup: dim, then spring in. A Dialog, so TalkBack focus and system Back behave. */
@Composable fun Popup(onDismiss: () -> Unit, dismissable: Boolean = true, scrim: Color = Color(0xB3120C38), content: @Composable BoxScope.() -> Unit) {
    val calm = LocalCalm.current
    val dismiss by rememberUpdatedState(onDismiss)
    Dialog(onDismiss, DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = dismissable, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        var on by remember { mutableStateOf(calm) }
        LaunchedEffect(Unit) { on = true }
        val a by animateFloatAsState(if (on) 1f else 0f, tween(180), label = "fade")
        val s by animateFloatAsState(if (on) 1f else .7f, if (calm) snap() else spring(.58f, 420f), label = "pop")
        Box(Modifier.fillMaxSize().drawBehind { drawRect(scrim, alpha = a) }
            .pointerInput(dismissable) { detectTapGestures { if (dismissable) dismiss() } }, contentAlignment = Alignment.Center) {
            Box(Modifier.systemBarsPadding().padding(horizontal = 18.dp, vertical = 12.dp).widthIn(max = 480.dp).graphicsLayer { alpha = a; scaleX = s; scaleY = s }
                .pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.Center) {
                Box(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 10.dp, horizontal = 6.dp), contentAlignment = Alignment.TopCenter, content = content)
            }
        }
    }
}
@Composable fun Stars(n: Int, size: Dp, modifier: Modifier = Modifier) = Row(modifier.clearAndSetSemantics { contentDescription = "$n of 3 stars" }) {
    for (i in 1..3) Art(if (i <= n) R.drawable.i_star else R.drawable.i_star_off, size)
}

/** Slowly turning light rays behind rewards. */
@Composable fun Sunburst(modifier: Modifier, color: Color = Color(0xFFFFE9A0)) {
    val calm = LocalCalm.current
    val a = if (calm) 0f else rememberInfiniteTransition(label = "rays").animateFloat(0f, 360f, infiniteRepeatable(tween(26_000, easing = LinearEasing)), label = "a").value
    androidx.compose.foundation.Canvas(modifier) {
        val r = size.minDimension / 2
        val brush = Brush.radialGradient(listOf(color.copy(alpha = .75f), color.copy(alpha = .25f), Color.Transparent), center, r)
        rotate(a) {
            for (i in 0 until 12) {
                val t = i * PI.toFloat() / 6; val w = .13f
                drawPath(Path().apply { moveTo(center.x, center.y); lineTo(center.x + r * cos(t - w), center.y + r * sin(t - w)); lineTo(center.x + r * cos(t + w), center.y + r * sin(t + w)); close() }, brush)
            }
        }
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .6f), Color.Transparent), center, r * .6f), r * .6f)
    }
}

/** Drifting lights, the game's signature ambient effect. Static when motion is reduced. */
@Composable fun Fireflies(modifier: Modifier = Modifier, count: Int = 18) {
    val calm = LocalCalm.current
    val t = if (calm) 4f else rememberInfiniteTransition(label = "flies").animateFloat(0f, 400f, infiniteRepeatable(tween(400_000, easing = LinearEasing)), label = "t").value
    androidx.compose.foundation.Canvas(modifier.fillMaxSize()) {
        for (i in 0 until count) {
            val sx = (i * 73 % 100) / 100f; val sy = (i * 41 % 97) / 97f; val sp = .25f + (i % 5) * .09f
            val x = (sx + .06f * sin(t * sp + i)) * size.width
            val y = ((sy - t * .012f * (1 + i % 3) + 100) % 1f) * size.height
            val g = .45f + .55f * (.5f + .5f * sin(t * 1.6f + i * 2))
            val r = (3 + i % 4) * density
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF3B0).copy(alpha = .8f * g), Color.Transparent), Offset(x, y), r * 3.2f), r * 3.2f, Offset(x, y))
            drawCircle(Color.White.copy(alpha = .9f * g), r * .45f, Offset(x, y))
        }
    }
}

@Composable fun Backdrop(chapter: Int, dim: Float = 0f, modifier: Modifier = Modifier) = Box(modifier.fillMaxSize()) {
    Image(painterResource(artId("bg_${chapter + 1}")), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    if (dim > 0) Box(Modifier.fillMaxSize().background(Ink.night.copy(alpha = dim)))
}

/** Gentle up-and-down idle motion. */
@Composable fun Modifier.bob(amount: Dp = 6.dp, ms: Int = 1400, tilt: Float = 0f): Modifier {
    if (LocalCalm.current) return this
    val v by rememberInfiniteTransition(label = "bob").animateFloat(-1f, 1f, infiniteRepeatable(tween(ms, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "v")
    return graphicsLayer { translationY = v * amount.toPx(); rotationZ = v * tilt }
}
@Composable fun Modifier.pulse(by: Float = .04f, ms: Int = 800): Modifier {
    if (LocalCalm.current) return this
    val v by rememberInfiniteTransition(label = "pulse").animateFloat(1f, 1f + by, infiniteRepeatable(tween(ms, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "v")
    return graphicsLayer { scaleX = v; scaleY = v }
}
/** Springs in from below after [delay] ms. */
@Composable fun Modifier.arrive(delay: Int = 0, from: Dp = 40.dp): Modifier {
    if (LocalCalm.current) return this
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(delay.toLong()); a.animateTo(1f, spring(.6f, 260f)) }
    return graphicsLayer { translationY = (1 - a.value) * from.toPx(); alpha = a.value.coerceIn(0f, 1f); val s = .85f + .15f * a.value; scaleX = s; scaleY = s }
}

@Composable fun TopBar(title: String, coins: Int?, onBack: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    BackButton(onBack)
    Title(title, 24.sp, modifier = Modifier.weight(1f).semantics { heading() })
    if (coins != null) Pill(R.drawable.i_coin, coins, "glowdrops") else Spacer(Modifier.size(52.dp))
}

@Composable fun BackButton(onBack: () -> Unit) = GlyphButton("Back", onBack) { c, k ->
    val p = Path().apply { moveTo(c.x + k * .5f, c.y - k * 1.1f); lineTo(c.x - k * .7f, c.y); lineTo(c.x + k * .5f, c.y + k * 1.1f) }
    drawPath(p, Color.White, style = androidx.compose.ui.graphics.drawscope.Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** A round-cornered button whose symbol is drawn rather than rendered. */
@Composable fun GlyphButton(label: String, onClick: () -> Unit, glyph: DrawScope.(center: Offset, unit: Float) -> Unit) {
    val sound = LocalSound.current
    val click = rememberGuard { sound?.play("tap"); onClick() }
    androidx.compose.foundation.Canvas(Modifier.size(52.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = click).semantics { contentDescription = label }) {
        chunk(Tone.PLUM, 0f, CornerRadius(size.width * .34f))
        glyph(Offset(size.width * .5f, size.height * .45f), size.width * .16f)
    }
}
