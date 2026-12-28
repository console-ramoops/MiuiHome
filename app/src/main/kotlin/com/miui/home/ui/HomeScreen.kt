package com.miui.home.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import kotlinx.coroutines.CancellationException
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.miui.home.R
import com.miui.home.home
import com.miui.home.launcher.LauncherOverlayConnection
import com.miui.home.launcher.AssistantOverlay.Blur
import com.miui.home.launcher.Launcher
import com.miui.home.launcher.SecondaryDisplayLauncher
import com.miui.home.recents.SpringMotion
import com.miui.home.recents.SwitchPreviewLayer
import com.miui.home.recents.Overview
import com.miui.home.recents.OverviewMotion
import com.miui.home.recents.DockHints
import com.miui.home.model.*
import com.miui.home.widget.currentTime
import com.miui.home.widget.currentWeather
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun HomeScreen(activity: Launcher) {
    val home = activity.home
    val state by home.state.collectAsStateWithLifecycle()
    val installed by home.catalog.collectAsStateWithLifecycle()
    val failed by home.lastFailure.collectAsStateWithLifecycle()
    val data = state
    if (data == null) {
        if (failed) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Glass(Modifier.clickable { home.initialize() }) {
                Text(stringResource(R.string.load_failed) + " · " + stringResource(R.string.retry),
                    Modifier.padding(20.dp), color = LocalHomeInk.current)
            }
        }
        return
    }
    val ui = remember(activity, data.laptop) { Interactions(activity) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val available = IntSize(constraints.maxWidth, constraints.maxHeight)
        if (activity is SecondaryDisplayLauncher) {
            CompositionLocalProvider(LocalDensity provides (activity.panelDensity ?: LocalDensity.current)) {
                ui.geometry = rememberGeometry(available, data, secondary = true)
                LaunchedEffect(activity.homeEvents, activity.workEvents) {
                    ui.homePressed()
                    ui.panel = Panel.DRAWER
                    ui.drawerProgress = 1f
                    ui.workOnly = activity.intent.action == android.content.Intent.ACTION_SHOW_WORK_APPS
                }
                BackHandler {
                    if (ui.drawerMenu != null) ui.drawerMenu = null
                    else if (activity.display?.displayId == android.view.Display.DEFAULT_DISPLAY) activity.finish()
                }
                AppDrawer(ui, data, installed, search = false)
            }
        } else {
            val pickingGrid = activity.pickingGrid
            val original = data.workspace.grid
            var proposed by rememberSaveable(pickingGrid, original.toString()) { mutableStateOf(original.toString()) }
            var displayed by remember(pickingGrid, original) { mutableStateOf(original.toString()) }
            val preview = remember(pickingGrid, original) { Animatable(1f) }
            LaunchedEffect(proposed, pickingGrid) {
                if (!pickingGrid) return@LaunchedEffect
                if (displayed != proposed) {
                    preview.animateTo(0f, tween((160 * data.durationScale).roundToInt()))
                    displayed = proposed
                }
                preview.animateTo(1f, spring(.83f, 322f / (data.durationScale * data.durationScale), .0005f))
            }
            val split = if (ui.tablet && !data.laptop && !data.simple && !pickingGrid) {
                home.splitScreen.homeStage.collectAsStateWithLifecycle().value?.takeIf {
                    it.root.width() == available.width && it.root.height() == available.height
                }
            } else null
            val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
            val shown = remember(data, displayed, pickingGrid, split, rtl, available) {
                when {
                    split != null && available.width > available.height -> {
                        val grid = tabletGrid(split.bounds.width() > split.bounds.height())
                        data.copy(workspace = data.workspace.rotateTablet(grid, rtl))
                    }
                    !pickingGrid -> data
                    else -> data.setting(Preference.GRID, displayed) ?: data
                }
            }
            val showRelay = ui.tablet && !shown.simple && !pickingGrid
            val relays = if (showRelay) visibleRelayTasks(shown, installed).take(2) else emptyList()
            val mirror = if (showRelay) home.mirror.desktop.collectAsStateWithLifecycle().value.takeIf { it.showIcon } else null
            val recentDock = if (showRelay) recentDockTasks(ui, shown, installed) else emptyList()
            val geometry = rememberGeometry(available, shown, relays = relays, mirror = mirror, recentDock = recentDock,
                split = split)
            ui.geometry = geometry
            val resize = ui.resizing
            val layout = if (resize == null || !ui.editing || resize.preview.grid != original) shown
                else shown.copy(workspace = resize.preview)
            key(ui) { WorkspaceSurface(ui, layout, installed, geometry) { preview.value } }
            if (pickingGrid) GridPicker(geometry, original, Grid.parse(proposed) ?: original,
                { proposed = it.toString() }, activity::finishGridPicker)
        }
    }
}

@Composable
private fun WorkspaceSurface(
    ui: Interactions, state: HomeState, catalog: Catalog, metrics: Geometry, previewAmount: () -> Float,
) {
    val activity = ui.activity
    val space = state.workspace
    val predictions = activity.primary && space.items.any(state::predicts)
    DisposableEffect(activity, predictions) {
        val service = ui.home.folderPredictions
        if (predictions) service.activate()
        onDispose { if (predictions) service.release() }
    }
    val assistant = state.enabled(Preference.ASSISTANT) && activity.primary
    val overlay = activity.assistant.takeIf { assistant && it.ready }
    // Only the local fallback occupies a page. The system pane has its own
    // drag detector and spring, and never changes the workspace page.
    val offset = if (assistant && overlay == null) 1 else 0
    val overlayMode = overlay?.blurMode ?: Blur.NONE
    val overlap = overlay?.overlap == true
    val translateOverlay = !overlap && overlayMode == Blur.NONE
    val direction = if (LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) -1f else 1f
    val defaultPage = offset + space.screens.indexOf(space.defaultScreen).coerceAtLeast(0)
    val count = space.screens.size + offset + if (ui.showsSparePage) 1 else 0
    val pager = rememberPagerState(initialPage = defaultPage) { count }
    val fling = remember(pager, metrics.unit) { WorkspaceFling(pager, metrics.unit) }
    val page = space.screens.getOrNull(pager.currentPage - offset) ?: if (pager.currentPage < offset) -1L else space.nextScreen
    val scope = rememberCoroutineScope()
    val duration = (320 * state.durationScale).roundToInt()
    val folder = space.items.firstOrNull { it.id == ui.folderId && it.isFolder }
    var presentedFolder by remember { mutableStateOf<Item?>(null) }
    val folderMotion = remember { FolderMotion() }
    LaunchedEffect(folder?.id) {
        if (folder != null) {
            presentedFolder = folder
            if (!folderMotion.expanded) folderMotion.play(true, state.durationScale, ui.folderChangeNanos)
        } else if (presentedFolder != null) {
            folderMotion.play(false, state.durationScale, ui.folderChangeNanos)
            presentedFolder = null
        }
    }
    val showingFolder = folder ?: presentedFolder
    var pagingFromFolder by remember { mutableStateOf(false) }
    val closingFolder = folder == null && presentedFolder != null
    LaunchedEffect(folder?.id, presentedFolder?.id, pager, overlay) {
        if (folder != null || presentedFolder == null) return@LaunchedEffect
        snapshotFlow { pager.isScrollInProgress || (overlay?.progress ?: 0f) > 0f }.first { it }
        // The live folder icon is part of the scrolling page. Hand it back
        // when a new page drag interrupts the closing preview.
        if (ui.folderId == null) {
            pagingFromFolder = pager.isScrollInProgress
            folderMotion.seek(0f)
            presentedFolder = null
        }
    }
    LaunchedEffect(pagingFromFolder, pager) {
        if (pagingFromFolder) {
            snapshotFlow { pager.isScrollInProgress }.first { !it }
            pagingFromFolder = false
        }
    }
    val stackPanel = ui.stackPanel
    LaunchedEffect(space.items) {
        ui.stackContent.keys.retainAll(space.items.filter { it.cell.container > 0 && it.isWidget }.map { it.id }.toSet())
    }
    LaunchedEffect(ui.menu) {
        if (ui.menu == null && ui.menuAnchor != null) {
            if (ui.customize == null && ui.stackPanel == null && ui.drag == null) {
                delay((450 * state.durationScale).toLong())
            }
            ui.menuAnchor = null
        }
    }
    val layer = activity.home.transitions.motion
    val overview = activity.home.overviewMotion
    val drag = overview.drag
    val entered by animateFloatAsState(if (overview.inline) 1f else 0f,
        if (drag != null) androidx.compose.animation.core.snap() else spring(.92f, 455f / state.durationScale))
    val overviewProgress by remember(overview) {
        derivedStateOf {
            if (overview.inline && overview.drag != null) 1f else maxOf(entered, overview.homePull)
        }
    }
    val showTasks by remember(overview) {
        derivedStateOf { overview.inline || overview.drag != null || overviewProgress > .003f }
    }
    val overviewDock = metrics.tablet && (state.laptop ||
        !ui.home.navigationActions.options.collectAsStateWithLifecycle().value.buttons)
    LaunchedEffect(ui.panel, ui.drawerTracking) {
        if (ui.drawerTracking) return@LaunchedEffect
        val target = if (ui.panel == Panel.DRAWER) 1f else 0f
        val start = ui.drawerProgress
        val velocity = ui.drawerVelocity
        val releasedAt = ui.drawerReleaseNanos ?: System.nanoTime()
        ui.drawerVelocity = 0f
        ui.drawerReleaseNanos = null
        if (target == start) return@LaunchedEffect
        val response = if (!state.laptop) .35 else if (metrics.size.width > metrics.size.height) .28 else .30
        val motion = SpringMotion(.95, response * state.durationScale)
        do {
            val t = withFrameNanos { (it - releasedAt).coerceAtLeast(0L) / 1_000_000_000f }
            val value = motion.position(t, start, target, velocity)
            ui.drawerProgress = value.coerceIn(0f, 1f)
        } while (abs(target - value) > .0005f && t < .65f * state.durationScale)
        ui.drawerProgress = target
    }
    val gridPreview = activity.pickingGrid
    LaunchedEffect(ui.editing, ui.draggingId, gridPreview, space) {
        if (!ui.editing) ui.dismissedSparePage = false
        if (ui.editing || ui.draggingId != null || gridPreview || !activity.primary) return@LaunchedEffect
        if (space.screens.none(space::canDeletePage)) return@LaunchedEffect
        // Let a provider finish inserting the items of a newly created page.
        delay(500L)
        ui.home.edit { current ->
            if (current.workspace != space) current else current.copy(workspace = space.trimPages())
        }
    }
    val zoom = ui.editZoom
    val showEditPanel = ui.editing || (zoom.preview && !state.locked)
    val externalDock = !gridPreview && !showEditPanel && ui.panel !in setOf(Panel.SETTINGS, Panel.EFFECTS, Panel.WIDGETS) &&
        floatingPadDock(ui, state, catalog, metrics, pager, direction)
    LaunchedEffect(gridPreview) { if (gridPreview) ui.homePressed() }
    val editing = ui.editing || gridPreview
    LaunchedEffect(zoom, zoom.releases, editing, metrics, state.durationScale) {
        zoom.settle(editing, metrics, state.durationScale)
    }
    val now = currentTime()
    val weather = currentWeather()
    val homeCount = activity.homeEvents
    val searchCount = activity.searchEvents
    val workCount = activity.workEvents
    val editCount = activity.editEvents
    if (state.laptop && activity.primary) {
        DisposableEffect(activity) {
            ui.home.desktopWindows.observe(true)
            onDispose { ui.home.desktopWindows.observe(false) }
        }
        val covered = showTasks || ui.showingDrawer || ui.folderId != null ||
            ui.panel == Panel.WIDGETS || ui.panel == Panel.SEARCH || ui.editing
        LaunchedEffect(covered) { ui.home.desktopWindows.cover(covered) }
        LaunchedEffect(space.grid) {
            if (ui.showingDrawer) ui.homePressed()
        }
    }

    val normal = activity.primary && !gridPreview && !showTasks && !ui.canGoBack &&
        overlay?.active != true && !pager.isScrollInProgress && page in space.screens
    val previewable = normal && page == space.defaultScreen
    DisposableEffect(activity, previewable) {
        if (previewable) ui.home.previewWindow = java.lang.ref.WeakReference(activity.window)
        onDispose {
            if (ui.home.previewWindow?.get() === activity.window) ui.home.previewWindow = null
        }
    }
    SideEffect {
        ui.activePage = page
        activity.userPresent?.workspace(metrics, page, normal && showingFolder == null)
        activity.assistantWidgets.geometry = metrics
        activity.assistantWidgets.editing = ui.editing
        if (activity.primary && page in space.screens) ui.home.activeScreen.value = page
    }
    DisposableEffect(activity, assistant, LocalWorkspaceMaterial.current) {
        if (assistant) activity.assistant.bind()
        onDispose { activity.assistant.release() }
    }
    DisposableEffect(ui, activity) {
        val lookup = ui::returnIcon
        val transitions = ui.home.transitions
        if (activity.primary) {
            transitions.locateIcon = lookup
            val widgets = com.miui.home.launcher.WidgetLaunch(ui)
            activity.widgetLaunch = widgets
            transitions.locateWidget = widgets::destination
            transitions.locatePair = widgets::pairDestination
            transitions.onReturnKey = { key ->
                if (ui.folderId != null) {
                    if (key == android.view.KeyEvent.KEYCODE_HOME) ui.homePressed() else ui.back()
                }
            }
        }
        onDispose {
            if (transitions.locateIcon === lookup) {
                transitions.locateIcon = null
                activity.widgetLaunch?.cancel()
                activity.widgetLaunch = null
                transitions.locateWidget = null
                transitions.locatePair = null
                transitions.onReturnKey = null
            }
        }
    }
    LaunchedEffect(activity, pager, offset, space.screens.size, direction, metrics.size) {
        if (!activity.primary) return@LaunchedEffect
        val screens = space.screens.size
        snapshotFlow { pager.currentPage - offset + pager.currentPageOffsetFraction }.collect { pagePosition ->
            val stride = metrics.size.width * direction
            ui.home.transitions.workspaceScrolled(pagePosition * stride, (pager.currentPage - offset) * stride)
            val horizontal = if (direction < 0) screens - 1 - pagePosition else pagePosition
            ui.home.wallpaperMotion.scroll(horizontal, screens)
        }
    }
    LaunchedEffect(space.defaultScreen, state.mode) {
        pager.scrollToPage(defaultPage.coerceIn(0, count - 1))
    }
    val requestedPage by ui.home.openPage.collectAsStateWithLifecycle()
    LaunchedEffect(requestedPage, space.screens) {
        if (!activity.primary) return@LaunchedEffect
        val screen = requestedPage ?: return@LaunchedEffect
        val index = space.screens.indexOf(screen)
        if (index >= 0) {
            pager.scrollToPage(index + offset)
            ui.home.openPage.compareAndSet(screen, null)
        }
    }
    LaunchedEffect(activity.pickerEditing) {
        if (activity.pickerEditing && !state.locked) ui.editing = true
    }
    LaunchedEffect(activity) {
        if (activity.primary) ui.home.organizer.preparing.collect {
            ui.home.transitions.finishIconReturns()
            ui.homePressed()
        }
    }
    LaunchedEffect(homeCount) {
        if (homeCount > 0) {
            val wasOpen = ui.canGoBack
            ui.homePressed()
            if (!wasOpen) pager.animateScrollToPage(defaultPage, animationSpec = tween(duration))
        }
    }
    LaunchedEffect(searchCount) { if (searchCount > 0) ui.panel = Panel.SEARCH }
    LaunchedEffect(workCount) {
        if (workCount > 0) {
            ui.workOnly = workCount > 0
            ui.panel = Panel.DRAWER
        }
    }
    LaunchedEffect(editCount) { if (editCount > 0) ui.edit() }
    LaunchedEffect(activity.classicPickerEvents) {
        if (activity.classicPickerEvents > 0 && !state.locked) {
            ui.edit()
            ui.panel = Panel.WIDGETS
        }
    }
    LaunchedEffect(folder, ui.folderId) { if (folder == null) ui.folderId = null }
    LaunchedEffect(state.locked) { if (state.locked && ui.editing) ui.homePressed() }
    val showDock by remember(pager, offset) {
        derivedStateOf {
            offset == 0 || pager.currentPage != 0 || pager.isScrollInProgress || pager.currentPageOffsetFraction > 0f
        }
    }
    val target by remember(ui, space, metrics) {
        derivedStateOf { if (ui.folderId == null && !ui.pagingDrag) ui.dropTarget() else null }
    }
    LaunchedEffect(target, ui.draggingId, space) {
        val placement = target
        if (placement == null || ui.draggingId == null) {
            ui.mergeTarget = null
            ui.displacement = emptyMap()
            return@LaunchedEffect
        }
        if (placement.partner != ui.mergeTarget) ui.mergeTarget = null
        delay(if (placement.partner == null) 145L else 110L)
        ui.preview(placement)
        if (placement.cell.container > 0) {
            delay(410)
            ui.enterFolder(placement.cell.container)
        }
    }
    val edge by remember(ui, metrics) {
        derivedStateOf {
            val x = ui.drag?.pointer?.x
            when {
                x == null || ui.folderId != null || ui.thumbnailTarget != null -> 0
                x < metrics.size.width * .055f -> -1
                x > metrics.size.width * .945f -> 1
                else -> 0
            }
        }
    }
    LaunchedEffect(edge, pager.settledPage, count) {
        if (edge != 0) {
            delay(450)
            val dest = pager.currentPage + edge
            if (dest in offset until count) pager.animateScrollToPage(dest, animationSpec = tween(duration))
        }
    }
    BackHandler {
        if (activity.search.active) activity.search.close()
        else if (overlay != null && overlay.progress > 0f) overlay.close()
        else if (ui.canGoBack) ui.back()
        else if (pager.currentPage != defaultPage) scope.launch { pager.animateScrollToPage(defaultPage) }
        else if (!activity.isDefaultHome()) activity.moveTaskToBack(true)
    }

    PredictiveBackHandler(enabled = folder != null && !ui.inModal && ui.draggingId == null &&
        ui.folderZone?.finishRename == null) { events ->
        val from = folderMotion.titlePosition
        try {
            var started = false
            events.collect {
                if (!started && it.progress > 0f) {
                    started = true
                    if (activity.primary) ui.home.transitions.finishIconReturns()
                }
                folderMotion.seek((from * (1f - it.progress)).coerceIn(.12f, 1f))
            }
            ui.back()
        } catch (cancelled: CancellationException) {
            scope.launch { folderMotion.play(true, state.durationScale) }
            throw cancelled
        }
    }

    val iconSize = (metrics.icon / metrics.density).dp
    val gestures = if (gridPreview) Modifier else Modifier.homeGestures(ui, pager, offset, direction, scope)
    val resize = if (metrics.tablet) {
        val snap = metrics.split?.resizing == true
        val motion = if (snap) androidx.compose.animation.core.snap<Float>() else spring<Float>(.92f, 390f)
        val scale = animateFloatAsState(metrics.workspaceScale, motion, label = "Split scale")
        val x = animateFloatAsState(metrics.workspaceX, motion, label = "Split X")
        val y = animateFloatAsState(metrics.workspaceY, motion, label = "Split Y")
        Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scaleX
            translationX = if (size.width > size.height) 0f else x.value
            translationY = y.value
        }
    } else Modifier
    // The folder plate sits above the pager. Route this drag through their
    // common parent until its fling has settled to avoid cancelling drops.
    val routePageDrag = ui.draggingId == null && (closingFolder || pagingFromFolder)
    val handoff = if (routePageDrag) Modifier.then(fling.observe()).scrollable(
        pager, Orientation.Horizontal, reverseDirection = direction > 0f, flingBehavior = fling,
    ) else Modifier
    Box(Modifier.fillMaxSize().then(gestures).then(handoff).graphicsLayer {
        val progress = maxOf(layer.blur, overviewProgress.coerceIn(0f, 1f))
        alpha = (1f - .55f * progress) * (activity.userPresent?.opacity ?: 1f)
        scaleX = minOf(layer.scale, overview.homeScale, 1f - .05f * overviewProgress.coerceIn(0f, 1f))
        scaleY = scaleX
    }) {
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black.copy(.13f * zoom.shade)) })
        Box(Modifier.fillMaxSize().graphicsLayer {
            val progress = overlay?.progress ?: 0f
            val dim = when {
                overlap -> .8f * (progress - .5f).coerceAtLeast(0f)
                overlayMode == Blur.BLACK -> progress
                else -> 0f
            }
            val home = 1f - ui.drawerProgress
            alpha = if (ui.panel == Panel.PAGES) 0f else
                (1f - .10f * folderMotion.backdrop) * (1f - dim) * home * home * home
            translationX = if (translateOverlay) direction * progress * size.width else 0f
            val overlayScale = if (overlayMode == Blur.BLACK) 1f - .1f * progress else 1f
            // ScreenLayerGetXController maps the desktop track from .95 to 1.
            scaleX = if (metrics.tablet && !metrics.laptop) overlayScale * (1f - .05f * folderMotion.backdrop)
                else overlayScale
            scaleY = scaleX
        }) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().then(resize).then(fling.observe()),
                userScrollEnabled = !routePageDrag && !ui.inModal && ui.draggingId == null && ui.resizing == null &&
                    folder == null && overlay?.active != true,
                beyondViewportPageCount = 0,
                flingBehavior = fling,
                key = { index -> if (index < offset) -1L else space.screens.getOrNull(index - offset) ?: space.nextScreen }
            ) { index ->
                if (index < offset) {
                    AssistantPage(ui, catalog, now, weather)
                } else {
                    val id = space.screens.getOrNull(index - offset) ?: space.nextScreen
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        if (!overlap && (overlayMode == Blur.VIEW || overlayMode == Blur.WINDOW)) {
                            alpha = 1f - .10f * (overlay?.progress ?: 0f)
                        }
                        val visibility = if (gridPreview) previewAmount() else 1f
                        alpha *= visibility.coerceIn(0f, 1f)
                        scaleX = zoom.scale * (.95f + .05f * visibility)
                        scaleY = scaleX
                        translationY = zoom.shift
                    }.pageEffect(pager, index, ui.previewEffect ?: state.get(Preference.EFFECT))) {
                        HomePage(ui, state, catalog, id, metrics, now, weather, showingFolder?.id)
                        if (gridPreview) Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {})
                    }
                }
            }
            if (activity.primary) layer.ReturningIcons(catalog, space, iconSize, aboveDock = false)
            if (showDock && !(state.laptop && ui.showingDrawer) && !(metrics.tablet && overview.inline)) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    val visible = if (offset != 0) 1f - pager.assistantProgress() else 1f
                    alpha = if (metrics.tablet && !metrics.laptop) visible * (1f - folderMotion.backdrop) else visible
                }) {
                    if (!gridPreview && !externalDock) {
                        EditLayer(!showEditPanel, metrics, state.durationScale, dockZoom = zoom) {
                            Hotseat(ui, state, catalog, metrics, showingFolder?.id)
                        }
                    }
                    if (metrics.tablet) {
                        Box(Modifier.fillMaxSize().then(resize).offset { IntOffset(
                            if (metrics.size.width > metrics.size.height) metrics.workspaceX.roundToInt() else 0, 0) }) {
                            Indicator(ui, state, metrics, pager, offset)
                        }
                    } else Indicator(ui, state, metrics, pager, offset)
                }
            }
        }

        if (showingFolder != null) {
            key(showingFolder.id) {
                Box(Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom.scale
                    scaleY = scaleX
                }) {
                    FolderSurface(ui, showingFolder, state, catalog, metrics, folderMotion, false)
                }
            }
        }
        EditLayer(showEditPanel && ui.panel != Panel.PAGES, metrics, state.durationScale) {
            EditControls(ui, state, catalog) { id ->
                if (ui.folderId != null) return@EditControls
                val index = if (id == space.nextScreen) space.screens.size else space.screens.indexOf(id)
                if (index >= 0 && index + offset < pager.pageCount) {
                    scope.launch { pager.animateScrollToPage(index + offset, animationSpec = spring(.93f, 350f)) }
                }
            }
        }
        val search = ui.panel == Panel.SEARCH
        val activeDrawer = ui.showingDrawer || search
        if (state.laptop && ui.showingDrawer && !ui.workOnly && !search) {
            Spacer(Modifier.fillMaxSize().drawBehind {
                drawRect(Color(0xFF828282).copy(alpha = ui.drawerProgress * .20f))
            })
            LaptopApps(ui, state, catalog, metrics, now, weather)
            if (!externalDock) Hotseat(ui, state, catalog, metrics, null)
        } else if (activeDrawer) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                val progress = if (search) 1f else ui.drawerProgress
                alpha = if (progress > 0f) 1f else 0f
                translationY = (1f - progress) * size.height
            }) {
                AppDrawer(ui, state, catalog, search)
            }
        }
        if (ui.panel == Panel.SETTINGS || ui.panel == Panel.EFFECTS) {
            QuickSettings(ui, state, pager, offset)
        }
        if (ui.panel == Panel.WIDGETS) WidgetPicker(ui, state)
        if (ui.panel == Panel.PAGES) PagePicker(ui, state, catalog) { id ->
            val index = space.screens.indexOf(id)
            if (index >= 0) scope.launch { pager.animateScrollToPage(index + offset) }
        }
        if (ui.panel == Panel.SEARCH_MENU) SearchBarMenu(ui, metrics)
        ui.menuAnchor?.let { item ->
            key(item.id) {
                ShortcutMenu(ui, item, catalog)
            }
        }
        if (stackPanel != null) ExpandedStack(ui, stackPanel, state, catalog, now, weather)
        ui.customize?.let { item ->
            val fields = ui.themeOptions[item.id]
            if (item.isWeather() || item.type == ItemType.MAML && !fields.isNullOrEmpty()) {
                ThemeWidgetEditor(ui, item, fields.orEmpty(), now, weather)
            } else CustomizeItem(ui, item, catalog)
        }
        if (ui.draggingId != null) DragSurface(ui, catalog)
        if (activity.primary) layer.ReturningIcons(catalog, space, iconSize, aboveDock = true)
    }
    if (activity.primary) {
        Spacer(Modifier.fillMaxSize().drawBehind {
            val shade = layer.blur * (1f - overviewProgress.coerceIn(0f, 1f))
            if (shade > 0f) drawRect(Color.Black.copy(alpha = .24f * shade))
        })
        layer.IconOverlay(catalog, iconSize)
        if (showTasks) {
            val pane = remember(overlay) {
                activity.search.takeIf { it.active } ?: overlay?.takeIf { it.active }
            }
            val cards: @Composable () -> Unit = {
                activity.Overview(state, 0, drag, { overviewProgress }, false) { overview.close() }
            }
            if (pane == null) cards()
            else OverlayOverview(pane, overview, { overviewProgress }, cards)
            if (overviewDock && !externalDock && overview.inline) {
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = overviewProgress.coerceIn(0f, 1f) }) {
                    Hotseat(ui, state, catalog, metrics, null)
                }
            }
        }
        overview.dock?.let { DockHints(it) }
        SwitchPreviewLayer(ui.home, state)
    }
}

// Search and Personal Assistant own separate focusable windows above the workspace.
// Keep the same task carousel above it until the exit animation completes.
@Composable
private fun OverlayOverview(
    pane: LauncherOverlayConnection, overview: OverviewMotion, progress: () -> Float, cards: @Composable () -> Unit,
) {
    var presented by remember { mutableStateOf(false) }
    if (!presented && !overview.inline && overview.homePull < 1f) return
    SideEffect { presented = true }
    Dialog(
        onDismissRequest = { overview.close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window, pane) {
            window?.apply {
                setDimAmount(0f)
                setWindowAnimations(0)
                isNavigationBarContrastEnforced = false
                WindowCompat.getInsetsController(this, decorView).isAppearanceLightNavigationBars = false
            }
            onDispose { pane.setOverviewProgress(0f) }
        }
        LaunchedEffect(pane) {
            snapshotFlow { progress().coerceIn(0f, 1f) }.collect { amount ->
                pane.setOverviewProgress(amount)
            }
        }
        cards()
    }
}

fun Launcher.isDefaultHome(): Boolean =
    getSystemService(android.app.role.RoleManager::class.java)?.isRoleHeld(android.app.role.RoleManager.ROLE_HOME) == true

private fun PagerState.assistantProgress() = (1f - currentPage - currentPageOffsetFraction).coerceIn(0f, 1f)

private fun Modifier.pageEffect(
    pager: PagerState, page: Int, effect: String,
): Modifier {
    // Avoid 3D camera projections and rotation passes on SkiaGL / Vulkan 1.0 GPUs.
    if (effect == "slide") return this
    return graphicsLayer {
        val fraction = (pager.currentPage - page + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
        alpha = 1f - abs(fraction)
    }
}

fun Modifier.at(rect: Rect, metrics: Geometry): Modifier =
    offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
        .size((rect.width / metrics.density).dp, (rect.height / metrics.density).dp)
