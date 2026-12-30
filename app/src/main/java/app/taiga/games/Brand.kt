package app.taiga.games

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.provider.Settings
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/** Tokens and shared pieces. Rules: .claude/skills/taiga-design/SKILL.md */
object Brand {
    val Orange = Color(0xFFFF4D00)
    val Black = Color(0xFF000000)
    val Charcoal = Color(0xFF242424)
    val White = Color(0xFFFFFFFF)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Switches system bar icon contrast so white screens show dark icons, then restores light icons on dispose. */
@Composable
fun SystemBars(darkIcons: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, darkIcons) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevStatus = controller?.isAppearanceLightStatusBars
        val prevNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = darkIcons
        controller?.isAppearanceLightNavigationBars = darkIcons
        onDispose {
            if (prevStatus != null) controller.isAppearanceLightStatusBars = prevStatus
            if (prevNav != null) controller.isAppearanceLightNavigationBars = prevNav
        }
    }
}

private fun mont(w: Int) = Font(
    R.font.montserrat,
    weight = FontWeight(w),
    variationSettings = FontVariation.Settings(FontVariation.weight(w)),
)

private val Mont = FontFamily(listOf(500, 700, 900).map { mont(it) })

fun brandType(weight: Int, size: TextUnit, color: Color = Brand.White): TextStyle =
    TextStyle(fontFamily = Mont, fontWeight = FontWeight(weight), fontSize = size, color = color)

/** One line that spans the available width exactly. */
@Composable
fun FitText(text: String, color: Color, modifier: Modifier = Modifier, maxSize: TextUnit = 96.sp) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val base = brandType(900, 100.sp, color)
        val measured = measurer.measure(text, base, softWrap = false, maxLines = 1).size.width
        val fitted = 100f * constraints.maxWidth / measured.coerceAtLeast(1)
        val size = minOf(fitted, maxSize.value).sp
        BasicText(text, style = brandType(900, size, color), maxLines = 1, softWrap = false)
    }
}

/** The down-left arrow on a 100-unit grid. Rotate 180 degrees for up-right. */
private val ArrowPath = Path().apply {
    moveTo(0f, 0f)
    lineTo(31f, 0f)
    lineTo(31f, 47f)
    lineTo(78f, 0f)
    lineTo(100f, 22f)
    lineTo(53f, 69f)
    lineTo(100f, 69f)
    lineTo(100f, 100f)
    lineTo(0f, 100f)
    close()
}

/** Draws the arrow with the centre of its solid corner (26.5, 73.5) at [at]. */
private fun DrawScope.arrow(at: Offset, unit: Float, color: Color, forward: Boolean) {
    withTransform({
        translate(at.x, at.y)
        scale(unit, unit, pivot = Offset.Zero)
        if (forward) rotate(180f, pivot = Offset.Zero)
        translate(-26.5f, -73.5f)
    }) { drawPath(ArrowPath, color) }
}

@Composable
fun ArrowGlyph(size: Dp, color: Color, forward: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val unit = this.size.width / 100f
        val corner = if (forward) Offset(73.5f, 26.5f) else Offset(26.5f, 73.5f)
        arrow(corner * unit, unit, color, forward)
    }
}

/** A tap that also reports where it landed, so a transition can start there. */
fun Modifier.launchTap(key: Any, onTap: (Offset) -> Unit): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val tap = rememberUpdatedState(onTap)
    val origin = remember { floatArrayOf(0f, 0f) }
    onGloballyPositioned {
        val p = it.positionInRoot()
        origin[0] = p.x
        origin[1] = p.y
    }.pointerInput(key) {
        detectTapGestures {
            haptic.performHapticFeedback(Hx.tick)
            tap.value(Offset(origin[0] + it.x, origin[1] + it.y))
        }
    }
}

class ArrowTransition {
    var running by mutableStateOf(false)
        private set
    internal var color = Brand.Black
    internal var forward = true
    internal var origin: Offset? = null
    internal val progress = Animatable(0f)

    /** 0 to 1 covers the screen, [swap] runs, 1 to 2 leaves it. */
    suspend fun run(from: Offset?, to: Color, goingForward: Boolean, animate: Boolean, swap: () -> Unit) {
        if (running) return
        if (!animate) {
            swap()
            return
        }
        origin = from
        color = to
        forward = goingForward
        progress.snapTo(0f)
        running = true
        try {
            progress.animateTo(1f, tween(180, easing = LinearEasing))
            swap()
            progress.animateTo(2f, tween(170, easing = LinearEasing))
        } finally {
            running = false
        }
    }
}

@Composable
fun motionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
}

@Composable
fun ArrowOverlay(t: ArrowTransition) {
    if (!t.running) return
    val density = LocalDensity.current
    Canvas(
        Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { it.consume() }
            }
        },
    ) {
        val p = t.progress.value
        val longest = maxOf(size.width, size.height)
        val startUnit = with(density) { 56.dp.toPx() } / 100f
        val fullUnit = longest * 1.1f / 53f
        val centre = Offset(size.width / 2f, size.height / 2f)
        if (p <= 1f) {
            val inset = with(density) { 52.dp.toPx() }
            val from = t.origin ?: Offset(if (t.forward) size.width - inset else inset, size.height - inset)
            val at = from + (centre - from) * p
            // Cubed, so it reads as an arrow before it becomes a wall of colour.
            val unit = startUnit + (fullUnit - startUnit) * p * p * p
            arrow(at, unit, t.color, t.forward)
        } else {
            val e = p - 1f
            val sign = if (t.forward) 1f else -1f
            val dx = sign * (73.5f * fullUnit + size.width) * e
            val dy = -sign * (73.5f * fullUnit + size.height) * e
            arrow(centre + Offset(dx, dy), fullUnit, t.color, t.forward)
        }
    }
}

/** Fully rounded button. Black by default; never square. */
@Composable
fun BrandPill(
    label: String,
    modifier: Modifier = Modifier,
    fill: Color = Brand.Black,
    ink: Color = Brand.White,
    onTap: () -> Unit,
) {
    Box(
        modifier
            .clip(CircleShape)
            .background(fill)
            .press(label) { onTap() }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = brandType(900, 13.sp, ink), maxLines = 1, softWrap = false)
    }
}
