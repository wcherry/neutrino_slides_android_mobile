package com.neutrino.slides.ui.editor

import android.app.Presentation
import android.content.Context
import android.graphics.Canvas
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.neutrino.slides.core.deck.Slide
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideTransition
import com.neutrino.slides.core.editor.SlideGeometry
import com.neutrino.slides.graph
import kotlinx.coroutines.delay
import kotlin.math.min

/**
 * The deck, full screen: tap the right side or swipe to go on, the left side to go back, and hold to
 * hide or show the controls. With a TV or projector connected the slides are there, and the phone
 * shows this slide, the next one, the notes and a clock.
 */
@Composable
fun Presenter(deck: SlideDeck, start: Int, onClose: (index: Int) -> Unit) {
    val context = LocalContext.current
    val prefs = context.graph.prefs
    val keepAwake by prefs.keepAwake.value.collectAsState()
    val advance by prefs.advanceSeconds.collectAsState()
    var index by rememberSaveable { mutableIntStateOf(start.coerceIn(deck.slides.indices)) }
    val display = rememberExternalDisplay()
    var failed by remember { mutableStateOf<Display?>(null) }
    val external = display?.takeIf { it != failed }
    fun go(to: Int) { if (to in deck.slides.indices) index = to }

    LaunchedEffect(index, advance) {
        if (advance > 0 && index < deck.slides.size - 1) { delay(advance * 1000L); go(index + 1) }
    }
    if (external != null) SecondScreen(external, deck, deck.slides[index]) { failed = external }

    Dialog(onDismissRequest = { onClose(index) }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(external == null, keepAwake) {
            val window = (view.parent as? DialogWindowProvider)?.window
            view.keepScreenOn = keepAwake
            if (window != null) {
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                val bars = WindowCompat.getInsetsController(window, view)
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (external == null) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
            }
            onDispose { view.keepScreenOn = false }
        }
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (external == null) FullScreen(deck, index, ::go) { onClose(index) } else Console(deck, index, ::go) { onClose(index) }
            }
        }
    }
}

@Composable
private fun FullScreen(deck: SlideDeck, index: Int, go: (Int) -> Unit, onClose: () -> Unit) {
    var controls by remember { mutableStateOf(true) }
    var notes by remember { mutableStateOf(false) }
    val at by rememberUpdatedState(index)
    Box(Modifier.fillMaxSize().pointerInput(Unit) {
        var moved = 0f
        detectHorizontalDragGestures(onDragStart = { moved = 0f }, onDragEnd = { if (moved < -40.dp.toPx()) go(at + 1) else if (moved > 40.dp.toPx()) go(at - 1) }) { change, by -> change.consume(); moved += by }
    }) {
        AnimatedContent(index, Modifier.fillMaxSize(), label = "slide", transitionSpec = { motion(SlideTransition.of(deck.slides[targetState].transition), targetState > initialState) }) { shown ->
            Fitted(deck, deck.slides[shown])
        }
        Row(Modifier.fillMaxSize()) {
            for (forward in listOf(false, true)) Box(Modifier.weight(1f).fillMaxHeight()
                .pointerInput(Unit) { detectTapGestures(onLongPress = { controls = !controls }) { go(if (forward) at + 1 else at - 1) } }
                .semantics { contentDescription = if (forward) "Next slide" else "Previous slide"; onClick { go(if (forward) at + 1 else at - 1); true } })
        }
        if (controls) Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, Modifier.background(SHADE, MaterialTheme.shapes.extraLarge)) { Icon(Icons.Filled.Close, "End presentation") }
                Spacer(Modifier.weight(1f))
                if (deck.slides[index].notes.isNotBlank()) IconButton(onClick = { notes = !notes }, Modifier.background(SHADE, MaterialTheme.shapes.extraLarge)) {
                    Icon(Icons.AutoMirrored.Filled.Notes, if (notes) "Hide speaker notes" else "Show speaker notes")
                }
                Text("${index + 1} / ${deck.slides.size}", Modifier.semantics { contentDescription = "Slide ${index + 1} of ${deck.slides.size}"; liveRegion = LiveRegionMode.Polite }.padding(start = 8.dp).background(SHADE, MaterialTheme.shapes.small).padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.weight(1f))
            if (notes && deck.slides[index].notes.isNotBlank()) Text(deck.slides[index].notes,
                Modifier.fillMaxWidth().background(SHADE).heightIn(max = 180.dp).verticalScroll(rememberScrollState()).padding(16.dp), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Under the controls, so that they can be read over a white slide. */
private val SHADE = Color(0xB3000000)

@Composable
private fun Fitted(deck: SlideDeck, slide: Slide, modifier: Modifier = Modifier) = BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val wide = maxWidth / maxHeight > SlideGeometry.ASPECT.toFloat()
    SlideView(slide, deck, if (wide) Modifier.fillMaxHeight() else Modifier.fillMaxWidth())
}

/** The nearest thing to what the web plays. */
private fun motion(transition: SlideTransition, forward: Boolean): ContentTransform {
    val time = tween<Float>(400)
    val way = if (forward) 1 else -1
    fun enter(side: Int) = slideInHorizontally(tween(400)) { it * side }
    fun leave(side: Int) = slideOutHorizontally(tween(400)) { it * side }
    return when (transition) {
        SlideTransition.NONE -> EnterTransition.None togetherWith ExitTransition.None
        SlideTransition.FADE, SlideTransition.DISSOLVE, SlideTransition.PIXELATE -> fadeIn(time) togetherWith fadeOut(time)
        SlideTransition.SLIDE_RIGHT, SlideTransition.GALLERY -> enter(way) togetherWith leave(-way)
        SlideTransition.SLIDE_LEFT -> enter(-way) togetherWith leave(way)
        SlideTransition.COVER, SlideTransition.WIPE -> enter(way) togetherWith fadeOut(time)
        SlideTransition.ZOOM, SlideTransition.CUBE, SlideTransition.FLIP -> (fadeIn(time) + scaleIn(time, 0.85f)) togetherWith fadeOut(time)
    }
}

// ── A second screen ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun rememberExternalDisplay(): Display? {
    val manager = LocalContext.current.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    fun find() = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
    var display by remember { mutableStateOf(find()) }
    DisposableEffect(manager) {
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) { display = find() }
            override fun onDisplayRemoved(id: Int) { display = find() }
            override fun onDisplayChanged(id: Int) {}
        }
        manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
        onDispose { manager.unregisterDisplayListener(listener) }
    }
    return display
}

@Composable
private fun SecondScreen(display: Display, deck: SlideDeck, slide: Slide, onFailed: () -> Unit) {
    val context = LocalContext.current
    val window = remember(display) { SlideWindow(context, display) }
    DisposableEffect(window) {
        // The display may be gone by now.
        try { window.show() } catch (e: WindowManager.InvalidDisplayException) { onFailed() }
        onDispose { window.dismiss() }
    }
    LaunchedEffect(window, slide) { window.show(slide, deck) }
}

private class SlideWindow(context: Context, display: Display) : Presentation(context, display) {
    private var slide: Slide? = null
    private var deck: SlideDeck? = null
    private val view = object : View(getContext()) {
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(android.graphics.Color.BLACK)
            val aspect = SlideGeometry.ASPECT.toFloat()
            val across = min(width.toFloat(), height * aspect)
            canvas.translate((width - across) / 2, (height - across / aspect) / 2)
            SlidePainter.draw(canvas, slide ?: return, deck ?: return, across)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(view)
    }

    fun show(slide: Slide, deck: SlideDeck) {
        this.slide = slide
        this.deck = deck
        view.invalidate()
    }
}

/** What the person presenting sees while the slides are on another screen. */
@Composable
private fun Console(deck: SlideDeck, index: Int, go: (Int) -> Unit, onClose: () -> Unit) {
    val started = rememberSaveable { SystemClock.elapsedRealtime() }
    var now by remember { mutableLongStateOf(started) }
    LaunchedEffect(Unit) { while (true) { now = SystemClock.elapsedRealtime(); delay(1000) } }
    val seconds = (now - started) / 1000
    val next = deck.slides.getOrNull(index + 1)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "End presentation") }
            Text("On the other screen", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text(if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60),
                Modifier.semantics { contentDescription = "Elapsed: ${seconds / 60} minutes" }, style = MaterialTheme.typography.titleLarge)
            Text("${index + 1} / ${deck.slides.size}", Modifier.padding(start = 16.dp), style = MaterialTheme.typography.labelLarge)
        }
        Box(Modifier.weight(2f)) { Fitted(deck, deck.slides[index]) }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (next == null) "Last slide" else "Next", style = MaterialTheme.typography.labelLarge)
            if (next != null) Box(Modifier.weight(1f)) { Fitted(deck, next) }
        }
        Text(deck.slides[index].notes.ifBlank { "No speaker notes" }, Modifier.weight(2f).fillMaxWidth().verticalScroll(rememberScrollState()), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { go(index - 1) }, Modifier.weight(1f), enabled = index > 0) { Text("Previous") }
            Button(onClick = { go(index + 1) }, Modifier.weight(1f), enabled = next != null) { Text("Next") }
        }
    }
}
