package com.szdict.app.ui.kit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.szdict.app.ui.theme.LocalDictionaryPalette
import com.szdict.app.ui.theme.LocalIsDark
import com.szdict.app.ui.theme.PaletteTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Dialogs and menus drawn inside the page, over it, where a popup of its own would take the page
 * away from screen readers for good ([popupsKeepThePage]). Elsewhere [LocalPageLayers] is null and
 * the platform's own dialogs and menus are used.
 */
internal class PageLayers {
    val open = mutableStateListOf<PageLayer>()
}

internal class PageLayer(val menu: Boolean, val sheet: Boolean = false, val veil: Boolean = !menu) {
    var content by mutableStateOf<@Composable BoxScope.() -> Unit>({})
    var onDismiss: () -> Unit = {}
    /** The control a menu hangs from, in the root. */
    var anchor by mutableStateOf(Rect.Zero)
    /** The focus may leave only once the layer closes. */
    var closing = false
}

internal val LocalPageLayers = staticCompositionLocalOf<PageLayers?> { null }

/** The page and whatever lies over it. A page under a dialog or menu is hidden from screen readers. */
@Composable
internal fun PageLayerHost(layers: PageLayers?, tooltips: TooltipHostState?, page: @Composable () -> Unit) {
    val covered = layers != null && layers.open.isNotEmpty()
    Box(Modifier.fillMaxSize().focusOutline()) {
        Box(if (covered) Modifier.fillMaxSize().hiddenFromAccessibility() else Modifier.fillMaxSize()) { page() }
        layers?.open?.forEach { layer -> key(layer) { LayerFrame(layer) } }
        tooltips?.let { TooltipOverlay(it, Modifier.matchParentSize()) }
    }
}

@Composable
private fun BoxScope.LayerFrame(layer: PageLayer) {
    val panel = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val inputMode = LocalInputModeManager.current
    val reduceMotion = LocalReduceMotion.current
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        runCatching { panel.requestFocus() }
        shown.moveTo(1f, reduceMotion, tween(120))
    }
    Box(
        Modifier.matchParentSize()
            .graphicsLayer { alpha = shown.value }
            .then(if (layer.veil) Modifier.background(Color.Black.copy(alpha = 0.6f)) else Modifier)
            .pointerInput(layer) { detectTapGestures { layer.onDismiss() } },
    )
    Box(
        Modifier.matchParentSize()
            .graphicsLayer { alpha = shown.value }
            .then(if (layer.menu) Modifier.menuPlace(layer) else if (layer.sheet) Modifier.padding(top = 48.dp) else Modifier.padding(24.dp)),
        contentAlignment = if (layer.menu) Alignment.TopStart else if (layer.sheet) Alignment.BottomCenter else Alignment.Center,
    ) {
        Box(
            Modifier
                .onKeyEvent { event ->
                    val step = when (event.key) {
                        Key.Escape -> null
                        Key.DirectionDown -> FocusDirection.Next
                        Key.DirectionUp -> FocusDirection.Previous
                        else -> return@onKeyEvent false
                    }
                    if (step != null && !layer.menu) return@onKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        if (step != null) focusManager.moveFocus(step)
                        else {
                            // Closed from the keyboard, even if a click opened it: the focus goes back.
                            inputMode.requestInputMode(InputMode.Keyboard)
                            layer.onDismiss()
                        }
                    }
                    true
                }
                .focusRequester(panel)
                // Tab goes round inside the layer.
                .focusProperties {
                    onExit = { if (!layer.closing) { if (requestedFocusDirection == FocusDirection.Next) panel.requestFocus() else cancelFocusChange() } }
                }
                .focusTarget()
                // A tap between the controls is not a tap outside.
                .pointerInput(layer) { detectTapGestures { } }
                .semantics { isTraversalGroup = true; if (!layer.menu) dialog() },
        ) { layer.content(this) }
    }
}

/** Below the control and level with its start, or above it where there is no room. */
private fun Modifier.menuPlace(layer: PageLayer): Modifier = layout { measurable, constraints ->
    val margin = 8.dp.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = 0, minHeight = 0,
            maxWidth = (constraints.maxWidth - 2 * margin).coerceAtLeast(0), maxHeight = (constraints.maxHeight - 2 * margin).coerceAtLeast(0),
        ),
    )
    layout(constraints.maxWidth, constraints.maxHeight) {
        val anchor = layer.anchor
        val x = anchor.left.roundToInt().coerceIn(margin, (constraints.maxWidth - placeable.width - margin).coerceAtLeast(margin))
        val lowest = (constraints.maxHeight - placeable.height - margin).coerceAtLeast(margin)
        val below = anchor.bottom.roundToInt()
        val y = if (below <= lowest) below else (anchor.top.roundToInt() - placeable.height).coerceIn(margin, lowest)
        placeable.place(IntOffset(x, y))
    }
}

/**
 * Keeps [content] open as a layer of the page for as long as this is composed. The control that
 * opens it takes [focusReturnsHere].
 */
@Composable
private fun OpenLayer(layers: PageLayers, menu: Boolean, onDismiss: () -> Unit, sheet: Boolean = false, veil: Boolean = !menu, content: @Composable BoxScope.() -> Unit) {
    val layer = remember { PageLayer(menu, sheet, veil) }
    // The host composes it outside the page: it takes the page's colours along (a book has its own, SET-040).
    val palette = LocalDictionaryPalette.current
    val dark = LocalIsDark.current
    val typography = MaterialTheme.typography
    SideEffect {
        layer.content = { PaletteTheme(palette, dark, typography) { content() } }
        layer.onDismiss = onDismiss
    }
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                layout(0, 0) { placeable.place(0, 0) }
            }
            .onGloballyPositioned { layer.anchor = it.parentLayoutCoordinates?.takeIf { p -> p.isAttached }?.boundsInRoot() ?: Rect.Zero },
    )
    DisposableEffect(layers, layer) {
        layers.open += layer
        onDispose {
            layer.closing = true
            layers.open -= layer
        }
    }
}

/** On the control that opens a dialog or menu: the keyboard focus comes back to it once that is no longer [open]. */
@Composable
internal fun Modifier.focusReturnsHere(open: Boolean): Modifier {
    if (LocalPageLayers.current == null) return this
    val control = remember { FocusRequester() }
    val inputMode = LocalInputModeManager.current
    var wasOpen by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        if (wasOpen && !open && inputMode.inputMode == InputMode.Keyboard) runCatching { control.requestFocus() }
        wasOpen = open
    }
    return focusRequester(control)
}

/** A dialog holding [content], which brings its own surface. */
@Composable
internal fun AppDialog(onDismissRequest: () -> Unit, content: @Composable () -> Unit) {
    val layers = LocalPageLayers.current
    if (layers == null) keepTextSize(content).let { sized -> Dialog(onDismissRequest = onDismissRequest) { sized() } }
    else OpenLayer(layers, menu = false, onDismissRequest) { content() }
}

/**
 * A list of things to do or set: a bottom sheet on phones, a dialog in a [wide] window. Each choice is a tap
 * away from the bottom of a phone, and a wide window has no use for a sheet across all of it. What does not fit
 * scrolls: behind the navigation bar at the bottom, and out of sight under a fade at the top. A [content] with a
 * list of its own sets [scrolls] to false and does the same with [fadeAtTop] and [sheetBottom].
 *
 * What closes it from inside goes through the [SheetCloser] the content is given, never straight to
 * [onDismissRequest]: a sheet that is simply taken away vanishes, or shrinks on iOS, instead of sliding out.
 *
 * Without a [veil] the page above the sheet keeps its true colours; a line then marks where the sheet begins.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSheet(onDismissRequest: () -> Unit, wide: Boolean, label: String, scrolls: Boolean = true, veil: Boolean = true, content: @Composable ColumnScope.(SheetCloser) -> Unit) {
    val palette = LocalDictionaryPalette.current
    val scroll = rememberScrollState()
    val scroller = if (scrolls) Modifier.fadeAtTop(palette.panel) { scroll.value.toFloat() }.verticalScroll(scroll) else Modifier
    val layers = LocalPageLayers.current
    val dismiss by rememberUpdatedState(onDismissRequest)
    val scope = rememberCoroutineScope()
    if (wide) {
        val reduceMotion = LocalReduceMotion.current
        val shown = remember { Animatable(0f) }
        val fading = if (layers == null) fadingDialog(if (veil) shown.value else 0f) else null
        val close = remember(fading != null) {
            var closing = false
            SheetCloser { then ->
                if (fading == null) { dismiss(); then() }
                else if (!closing) { closing = true; scope.launch { shown.moveTo(0f, reduceMotion, tween(150)); dismiss(); then() } }
            }
        }
        val panel: @Composable () -> Unit = {
            Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().semantics { paneTitle = label }, MaterialTheme.shapes.extraLarge, palette.panel, palette.fg) {
                Column(scroller.padding(top = 20.dp, bottom = if (scrolls) 12.dp else 0.dp)) { content(close) }
            }
        }
        if (fading == null) AppDialog(onDismissRequest, panel)
        else {
            LaunchedEffect(Unit) { shown.moveTo(1f, reduceMotion, tween(150)) }
            val sized = keepTextSize(panel)
            Dialog({ close() }, fading) { Box(Modifier.graphicsLayer { alpha = shown.value }) { sized() } }
        }
        return
    }
    val state = if (layers == null) rememberModalBottomSheetState(skipPartiallyExpanded = true) else null
    val close = remember(state) {
        SheetCloser { then ->
            if (state == null) { dismiss(); then() }
            // Caught and pulled up again on its way out, it stays.
            else scope.launch { state.hide() }.invokeOnCompletion { if (!state.isVisible) { dismiss(); then() } }
        }
    }
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().scrollsApartFromSheet().then(scroller).padding(bottom = if (scrolls) sheetBottom(false) else 0.dp).semantics { paneTitle = label }) { content(close) }
    }
    if (state != null) {
        val sized = keepTextSize(body)
        ModalBottomSheet(
            onDismissRequest, sheetState = state,
            containerColor = palette.panel, contentColor = palette.fg,
            dragHandle = { if (veil) SheetHandle() else Box(Modifier.fillMaxWidth().sheetEdge(palette.border, 16.dp), contentAlignment = Alignment.Center) { SheetHandle() } },
            scrimColor = if (veil) BottomSheetDefaults.ScrimColor else Color.Transparent,
            // The bottom inset is part of what scrolls.
            contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Top) },
        ) { ClearNavigationBar(); sized() }
    } else if (layers != null) OpenLayer(layers, menu = false, onDismissRequest, sheet = true, veil = veil) {
        Surface(Modifier.widthIn(max = 640.dp).fillMaxWidth(), RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), palette.panel, palette.fg) {
            Column(if (veil) Modifier else Modifier.sheetEdge(palette.border, 28.dp), horizontalAlignment = Alignment.CenterHorizontally) { SheetHandle(); body() }
        }
    }
}

/** A line round the top and the sides, with the [corner] of the sheet (the platform sheet takes the theme's extra large one); what is below is cut off with the sheet. */
private fun Modifier.sheetEdge(color: Color, corner: Dp): Modifier = drawBehind {
    drawRoundRect(color, size = Size(size.width, size.height + 4000.dp.toPx()), cornerRadius = CornerRadius(corner.toPx()), style = Stroke(2.dp.toPx()))
}

/** Closes an [AppSheet] the way a drag does, then does what was asked. */
internal class SheetCloser(private val run: (then: () -> Unit) -> Unit) {
    operator fun invoke(then: () -> Unit = {}) = run(then)
}

/** The room under the last row of a sheet: clear of the navigation bar, which a dialog ([wide]) does not touch. */
@Composable
internal fun sheetBottom(wide: Boolean): Dp = 12.dp + if (wide) 0.dp else WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()

/** Lets what scrolls out at the top fade into [color]; nothing is covered before it has [scrolled] (in pixels). */
internal fun Modifier.fadeAtTop(color: Color, scrolled: () -> Float): Modifier = drawWithContent {
    drawContent()
    val strength = (scrolled() / 24.dp.toPx()).coerceIn(0f, 1f)
    if (strength > 0f) {
        val height = 40.dp.toPx()
        drawRect(
            Brush.verticalGradient(0f to color, 0.35f to color.copy(alpha = 0.82f), 1f to color.copy(alpha = 0f), endY = height),
            size = Size(size.width, height), alpha = strength,
        )
    }
}

@Composable
private fun SheetHandle() {
    Box(Modifier.padding(vertical = 12.dp).size(32.dp, 4.dp).background(LocalDictionaryPalette.current.border, RoundedCornerShape(2.dp)))
}

/** The Material 3 alert dialog. */
@Composable
internal fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
) {
    val palette = LocalDictionaryPalette.current
    if (LocalPageLayers.current == null) {
        AlertDialog(
            onDismissRequest = onDismissRequest, confirmButton = keepTextSize(confirmButton), dismissButton = keepTextSize(dismissButton),
            title = keepTextSize(title), text = keepTextSize(text),
            containerColor = palette.panel, titleContentColor = palette.fg, textContentColor = palette.fg,
        )
        return
    }
    AppDialog(onDismissRequest) {
        Surface(Modifier.widthIn(min = 280.dp, max = 560.dp), MaterialTheme.shapes.extraLarge, palette.panel, palette.fg) {
            Column(Modifier.width(IntrinsicSize.Max).padding(24.dp)) {
                Box(Modifier.padding(bottom = 16.dp).semantics { heading() }) { ProvideTextStyle(MaterialTheme.typography.headlineSmall, title) }
                Box(Modifier.weight(1f, fill = false).padding(bottom = 24.dp)) { ProvideTextStyle(MaterialTheme.typography.bodyMedium, text) }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    dismissButton()
                    confirmButton()
                }
            }
        }
    }
}

/** The Material 3 menu of the control it shares a box with. */
@Composable
internal fun AppMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    shape: Shape = MenuDefaults.shape,
    tonalElevation: Dp = MenuDefaults.TonalElevation,
    content: @Composable ColumnScope.() -> Unit,
) {
    val layers = LocalPageLayers.current
    val palette = LocalDictionaryPalette.current
    val border = BorderStroke(1.dp, palette.border)
    if (layers == null) {
        val density = LocalDensity.current
        DropdownMenu(
            expanded, onDismissRequest, containerColor = palette.panel, shape = shape, tonalElevation = tonalElevation,
            border = border, content = { CompositionLocalProvider(LocalDensity provides density) { content() } },
        )
        return
    }
    if (expanded) OpenLayer(layers, menu = true, onDismissRequest) {
        Surface(shape = shape, color = palette.panel, contentColor = palette.fg, border = border, shadowElevation = MenuDefaults.ShadowElevation) {
            Column(Modifier.width(IntrinsicSize.Max).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = content)
        }
    }
}
