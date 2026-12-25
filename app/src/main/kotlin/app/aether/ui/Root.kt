package app.aether.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.aether.Container
import app.aether.core.designsystem.boot.LiquidLensBoot
import app.aether.core.designsystem.component.Haptics
import app.aether.core.designsystem.component.LocalHaptics
import app.aether.core.designsystem.component.Txt
import app.aether.core.designsystem.glass.LocalReduceMotion
import app.aether.core.designsystem.theme.Ink
import app.aether.core.designsystem.theme.Motion
import app.aether.ui.common.LocalContainer
import app.aether.ui.onboarding.MastheadStyle
import app.aether.ui.onboarding.Onboarding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import app.aether.core.designsystem.glass.GlassQuality
import app.aether.core.designsystem.glass.LocalGlassQuality
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import app.aether.core.model.Artwork
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalContext
import app.aether.R
import app.aether.core.designsystem.art.ArtTreatment
import app.aether.core.designsystem.art.TreatedArtwork
import app.aether.core.designsystem.component.FolderCard
import app.aether.core.designsystem.component.FolderFile
import app.aether.core.designsystem.glass.GlassHost
import app.aether.core.designsystem.glass.liquidGlass
import app.aether.core.designsystem.theme.Corners
import app.aether.core.designsystem.motion.Becoming
import app.aether.core.designsystem.theme.FluidSpring
import android.os.Build
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.lerp

private enum class Stage { Boot, Welcome, App }

/** The rooms' way into focus, as a rehearsal takes it: steps close enough to meet every size of blur on it. */
private val Focusing = floatArrayOf(1f, 0.84f, 0.7f, 0.58f, 0.48f, 0.4f, 0.33f, 0.27f, 0.22f, 0.17f, 0.13f, 0.1f, 0.07f, 0.045f, 0.025f, 0.01f)

/**
 * What the opening hands on, and where to: the corner capsule's place on screen (the boot film rolls
 * up into it) and the welcome's wordmark's (the film's wordmark rises into it), each with its own
 * opacity, held back while what's arriving is still on its way.
 */
@Stable
class Arrival {
    var corner by mutableStateOf(Rect.Zero)
    var cornerAlpha by mutableFloatStateOf(1f)

    var masthead by mutableStateOf(Rect.Zero)
    var mastheadAlpha by mutableFloatStateOf(1f)

    /**
     * How far Home's page has scrolled its masthead up, in pixels, or null when the masthead isn't
     * the page's first row (or Home isn't showing): the day's capsule rides with it, and is gone
     * when it is.
     */
    var homeScroll by mutableStateOf<(() -> Int?)?>(null)
}

val LocalArrival = staticCompositionLocalOf { Arrival() }

/**
 * The whole app: the boot film on a cold start, the welcome the first time, then the rooms.
 *
 * The film has the phone to itself while it moves. (The rooms used to be made and drawn under it from
 * its first frame, all of them out of sight: it opened at a dozen frames a second and never came to the
 * screen's own pace.) Home's page is asked for meanwhile, and the rooms are made under the film once its
 * wordmark stands still; when they're ready the film gives way. It doesn't just fade: once you've been
 * in, it rolls up into the corner capsule over the rooms; the first time, its wordmark rises to become
 * the welcome's.
 */
@Composable
fun AetherRoot(container: Container, playBoot: Boolean, systemReducesMotion: Boolean, previewWelcome: Boolean = false) {
    val view = LocalView.current
    val reducePref by container.settings.reduceMotion.collectAsStateWithLifecycle()
    val reduce = reducePref || systemReducesMotion
    val onboarded by container.settings.onboarded.collectAsStateWithLifecycle()
    val simpleGlass by container.settings.simpleGlass.collectAsStateWithLifecycle()
    val haptics = remember(view) { Haptics(view) { container.settings.haptics.value } }
    val scope = rememberCoroutineScope()
    val arrival = remember { Arrival().apply { if (playBoot) cornerAlpha = 0f } }
    // Previewing (debug builds), the welcome is shown as if for the first time and nothing is saved.
    val welcomed = container.settings.onboarded.value && !previewWelcome
    var stage by remember { mutableStateOf(if (playBoot) Stage.Boot else if (welcomed) Stage.App else Stage.Welcome) }
    var filmShown by remember { mutableStateOf(playBoot) }
    // The film's wordmark stands: from here on what's made under it can't be seen being made.
    var filmStill by remember { mutableStateOf(!playBoot) }
    // The rooms come into focus as the capsule lands, and each few pixels of a blur are a program of their own
    // that the phone's graphics must load the first time (up to 12 ms apiece, on the way to the corner). So they
    // come into focus once beforehand, a step a frame, out of sight behind the film.
    var rehearsed by remember { mutableStateOf(!playBoot || reduce) }
    var focus by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(filmStill) {
        if (!filmStill || rehearsed) return@LaunchedEffect
        for (step in Focusing) { focus = step; withFrameNanos { } }
        focus = 1f
        rehearsed = true
    }
    var rising by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    val film = remember { Animatable(1f) }
    val roll = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    val welcome = remember { Animatable(1f) }

    fun filmEnded() {
        if (finished) return
        finished = true
        scope.launch {
            if (welcomed) {
                stage = Stage.App
                if (reduce) {
                    arrival.cornerAlpha = 1f
                    film.animateTo(0f, tween(Motion.Medium))
                } else {
                    roll.animateTo(1f, tween(RollMs, easing = LinearEasing)) { arrival.cornerAlpha = ((value - 0.82f) / 0.18f).coerceIn(0f, 1f) }
                }
            } else {
                stage = Stage.Welcome
                if (reduce) {
                    film.animateTo(0f, tween(Motion.Medium))
                } else {
                    // The welcome's own wordmark waits; the film's sharpens into it, then rises.
                    arrival.mastheadAlpha = 0f
                    rising = true
                    launch { film.animateTo(0f, tween(420, delayMillis = 120)) }
                    delay(260)
                    rise.animateTo(1f, Motion.fluid(0.9f, 1f))
                    arrival.mastheadAlpha = 1f
                    rising = false
                }
            }
            filmShown = false
        }
    }

    CompositionLocalProvider(
        LocalContainer provides container,
        LocalHaptics provides haptics,
        LocalReduceMotion provides reduce,
        LocalGlassQuality provides if (simpleGlass) GlassQuality.Simple else GlassQuality.Liquid,
        LocalArrival provides arrival,
    ) {
        // No black of its own: the window is already black (the theme), and a second coat was a whole
        // screen painted again on every frame for nothing.
        Box(Modifier.fillMaxSize()) {
            if (onboarded && filmStill) {
                val blurPx = with(LocalDensity.current) { 22.dp.toPx() }
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        // While the film becomes the pill in the middle of the screen, the rooms around
                        // it are out of focus; they come into focus as the pill lands in its corner. (Out
                        // of focus already under the film, so that the blur is ready when it gives way.)
                        val v = if (filmShown && !reduce) min(focus, veil(roll.value)) else 0f
                        renderEffect = if (v > 0.002f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BlurEffect(blurPx * v, blurPx * v, TileMode.Clamp) else null
                    },
                ) { Shell() }
            }
            if (stage == Stage.Welcome) {
                Onboarding(
                    onDone = {
                        if (!previewWelcome) container.settings.setOnboarded()
                        scope.launch {
                            launch { Animatable(arrival.cornerAlpha).animateTo(1f, tween(900, delayMillis = 300)) { arrival.cornerAlpha = value } }
                            welcome.animateTo(0f, tween(900, easing = Motion.Editorial))
                            stage = Stage.App
                        }
                    },
                    modifier = Modifier.graphicsLayer { alpha = welcome.value },
                )
            }
            // While the film's last frame stands, the things a first touch will need are drawn once out of
            // sight: their code and their GPU shaders are ready before they're wanted.
            if (filmShown && filmStill && stage != Stage.Welcome) Warmup()
            if (filmShown) {
                Morph({ roll.value }, corner = { arrival.corner }, warming = { filmStill && !finished }, modifier = Modifier.graphicsLayer { alpha = film.value }) {
                    LiquidLensBoot(
                        onStill = { filmStill = true },
                        ready = { !welcomed || rehearsed && arrival.corner.width > 0f },
                        onFinished = ::filmEnded,
                    )
                }
            }
            if (rising) RisingWordmark(rise, arrival.masthead)
        }
    }
}

/**
 * The film becoming the corner capsule. The screen draws in around the wordmark, as the Dynamic Island
 * takes something in, and the wordmark draws in with it, until the film is a pill of black holding
 * AETHER whole with the rooms showing all round it. Before it has quite stopped it sets off for the
 * corner, up and over in a curve, narrowing to the capsule's size; on the way AETHER gives way to the
 * cross of light and the day, and the black to glass, until it is the capsule, which takes over.
 *
 * While [warming], before it begins, the capsule is drawn where nobody sees it (its body behind the
 * film, its face at next to nothing), so that the phone has its shaders when it's wanted.
 */
@Composable
private fun Morph(t: () -> Float, corner: () -> Rect, warming: () -> Boolean, modifier: Modifier = Modifier, film: @Composable () -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val path = remember(w, h, density) { MorphPath(w, h, density) }
        // The capsule's body, under the film: it shows as the film thins away.
        Box(
            Modifier.fillMaxSize().drawBehind {
                val k = if (warming()) SetsOff + 0.2f else t()
                if (k <= SetsOff) return@drawBehind
                val win = path.window(k, corner())
                val up = flown(k, Up)
                val body = path.leaving(k)
                val rim = body * Becoming.ramp(up, 0f, 0.4f)
                val outline = Path().apply { addRoundRect(RoundRect(win, CornerRadius(path.radius(k, win)))) }
                // Black as it leaves the middle; half way to the corner it greys toward the capsule's glass.
                val fill = lerp(Color.Black, CapsuleGrey, Becoming.ramp(up, 0.35f, 0.85f))
                drawPath(outline, fill.copy(alpha = fill.alpha * body))
                drawPath(outline, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.38f * rim), Color.White.copy(alpha = 0.06f * rim)), startY = win.top, endY = win.bottom), style = Stroke(1.dp.toPx()))
            },
        )
        // The film, drawn in to the capsule and then carried with it.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val k = t()
                    val early = k <= 0f && warming()
                    if (k <= 0f && !early) return@graphicsLayer
                    val win = path.window(k, corner())
                    shape = Window(win, path.radius(k, win))
                    clip = true
                    // The film is one picture by now: it fades by itself, with no second screenful made for it.
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = if (early) 1f - Unseen else 1f - Becoming.ramp(flown(k, Up), 0.15f, 0.65f)
                },
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val k = t()
                        if (k <= 0f) return@graphicsLayer
                        val s = path.wordmark(k, corner())
                        scaleX = s
                        scaleY = s
                        val home = path.capsule.center
                        transformOrigin = TransformOrigin(home.x / size.width, home.y / size.height)
                        val at = path.centre(home, k, corner())
                        translationX = at.x - home.x
                        translationY = at.y - home.y
                    },
            ) { film() }
        }
        // The capsule's face arriving: drawn at the real capsule's size and carried to wherever the capsule is.
        val target = corner()
        if (target.width > 0f) {
            DayCapsule(
                Modifier
                    .offset { IntOffset(target.left.roundToInt(), target.top.roundToInt()) }
                    .graphicsLayer {
                        val k = t()
                        if (k <= SetsOff) { alpha = if (warming()) Unseen else 0f; return@graphicsLayer }
                        val win = path.window(k, corner())
                        val s = win.height / target.height
                        scaleX = s
                        scaleY = s
                        translationX = win.center.x - target.center.x
                        translationY = win.center.y - target.center.y
                        // Once AETHER has as good as gone: two lines of type never show through each other.
                        alpha = Becoming.ramp(flown(k, Up), 0.6f, 0.97f) * path.leaving(k)
                    },
            )
        }
    }
}

/** Drawn, but at one part in 256: less than the eye finds on black. */
private const val Unseen = 0.004f

/** How long the film's whole roll takes. */
private const val RollMs = 1080

/** Where the screen has drawn in to its pill, as a fraction of the whole. */
private const val DrawnIn = 480f / RollMs

/**
 * Where the pill sets off for its corner: before it has quite drawn in. (It used to draw in, stop, stand
 * for an eighth of a second and then go, and the stop read as a stall.)
 */
private const val SetsOff = 290f / RollMs

/** AETHER in its pill, against the size the film leaves it at. */
private const val InItsPill = 0.62f

/** How tall the wordmark's ink is against its width. */
private const val InkTall = 0.335f

/**
 * The morph's geometry. The pill the screen draws in to sits round the film's wordmark, whole: the
 * film's world is two units tall at least, widened to fit 0.82 either side of centre, and its
 * wordmark's ink fills 1.09 units of it.
 */
private class MorphPath(private val w: Float, private val h: Float, private val density: Density) {
    val capsule: Rect
    private val screenRadius = with(density) { 36.dp.toPx() }

    init {
        val half = max(1f, 0.82f / (w / h))
        val unit = h / (2f * half)
        val cx = w / 2f
        val cy = h / 2f * (1f - 0.01f / half)
        val ink = 1.09f * unit * InItsPill
        val cw = ink + with(density) { 52.dp.toPx() }
        val ch = ink * InkTall + with(density) { 28.dp.toPx() }
        capsule = Rect(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f)
    }

    private fun drawn(t: Float) = Motion.Glide.transform((t / DrawnIn).coerceIn(0f, 1f))

    /** Where something centred on [from] in the middle of the screen is at [t], on its way to the [corner]. */
    fun centre(from: Offset, t: Float, corner: Rect): Offset {
        val to = landing(corner, density).center
        return Offset(lerp(from.x, to.x, flown(t, Across)), lerp(from.y, to.y, flown(t, Up)))
    }

    fun window(t: Float, corner: Rect): Rect {
        val at = lerp(Rect(0f, 0f, w, h), capsule, drawn(t))
        if (t <= SetsOff) return at
        val to = landing(corner, density)
        val up = flown(t, Up)
        val half = Offset(lerp(at.width, to.width, up) / 2f, lerp(at.height, to.height, up) / 2f)
        val c = centre(at.center, t, corner)
        return Rect(c.x - half.x, c.y - half.y, c.x + half.x, c.y + half.y)
    }

    /** The screen's own corners as it begins (from square, so nothing shows at them before it does), then a pill's. */
    fun radius(t: Float, win: Rect): Float {
        val corners = screenRadius * (t / 0.03f).coerceIn(0.03f, 1f)
        return min(lerp(corners, capsule.height / 2f, drawn(t)), win.height / 2f)
    }

    /** The wordmark's size at [t], against the film's: drawn in with the screen, then carried in its pill. */
    fun wordmark(t: Float, corner: Rect): Float =
        lerp(1f, InItsPill, drawn(t)) * lerp(1f, landing(corner, density).height / capsule.height, flown(t, Up))

    /** The body and face give way to the real capsule at the very end. */
    fun leaving(t: Float): Float = 1f - ((t - 0.92f) / 0.08f).coerceIn(0f, 1f)
}

/**
 * How far the pill has flown at [t], on one of its two springs: critically damped (Apple's), so that it
 * comes to its corner and stops exactly there. It never passes the capsule and comes back: the old
 * ease did, and the pill rose above its place at the very end and snapped down.
 */
private fun flown(t: Float, spring: FluidSpring): Float {
    if (t <= SetsOff) return 0f
    if (t >= 1f) return 1f
    return (1f + spring.solve(-1f, 0f, (t - SetsOff) * RollMs / 1000f).first).coerceIn(0f, 1f)
}

/** Up sooner than across: a curve, as a thing moved by hand takes, where one spring for both drew a ruled line. */
private val Up = FluidSpring(0.42f, 1f)
private val Across = FluidSpring(0.5f, 1f)

/** How out of focus the rooms are: quite, while the film draws in, clearing as the pill lands. */
private fun veil(t: Float): Float = 1f - flown(t, Up)

/** The corner capsule's glass, as the pill arrives at it: its grey tint over the page. */
private val CapsuleGrey = Color(0xFF3A3A3A).copy(alpha = 0.62f)

/** Where the film lands: the capsule, or where it will be if it hasn't been laid out yet. */
private fun landing(corner: Rect, density: Density): Rect = with(density) {
    if (corner.width > 0f) corner else Rect(20.dp.toPx(), 52.dp.toPx(), 210.dp.toPx(), 96.dp.toPx())
}

private class Window(private val rect: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

/**
 * The film's wordmark, taken over in type at the size and place the film left it, rising into the
 * welcome's. Where the film draws it follows from the film's own stage: its world is two units tall
 * at least, widened to fit 0.82 either side of centre, and the wordmark's ink fills 1.09 units of it.
 */
@Composable
private fun RisingWordmark(rise: Animatable<Float, *>, target: Rect) {
    if (target.width <= 0f) return
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val half = max(1f, 0.82f / (w / h))
        val unit = h / (2f * half)
        val from = Offset(w / 2f, h / 2f * (1f - 0.01f / half))
        val startScale = 1.09f * unit * 1.04f / target.width
        Txt(
            "Aether",
            MastheadStyle,
            modifier = Modifier
                .offset { IntOffset(target.left.roundToInt(), target.top.roundToInt()) }
                .graphicsLayer {
                    val e = rise.value
                    val s = lerp(startScale, 1f, e)
                    scaleX = s
                    scaleY = s
                    translationX = lerp(from.x, target.center.x, e) - target.center.x
                    translationY = lerp(from.y, target.center.y, e) - target.center.y
                },
        )
    }
}

/** A folder, a capsule of glass and a printed picture, drawn invisibly for a moment under the film. */
@Composable
private fun Warmup() {
    val context = LocalContext.current
    val art = remember { Artwork.single("android.resource://${context.packageName}/${R.drawable.art_statue}", 493, 740) }
    GlassHost(Modifier.size(160.dp).graphicsLayer { alpha = Unseen }, content = {
        TreatedArtwork(art, ArtTreatment.Halftone(), Modifier.fillMaxSize(), sizeHintPx = 200)
    }, overlay = {
        FolderCard("", null, art, listOf(FolderFile("", art)), onOpen = {}, width = 120.dp, opened = true)
        Box(Modifier.size(120.dp, 44.dp).liquidGlass(Corners.Pill))
        // The wave a song going into the phone sends across the screen, so that its first frame isn't a long one.
        val wave = remember { app.aether.core.designsystem.art.PullRipple().also { it.warm() } }
        Box(Modifier.size(120.dp, 44.dp).then(with(app.aether.core.designsystem.art.PullRippleWarm) { of(wave) }))
    })
}
