package com.drdisagree.teledrive.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.window.core.layout.WindowSizeClass
import com.drdisagree.teledrive.core.common.NotificationDestinations
import com.drdisagree.teledrive.core.files.PendingShare
import com.drdisagree.teledrive.domain.model.AppLanguage
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.presentation.applock.LockScreen
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.LocalCompactLayout
import com.drdisagree.teledrive.presentation.components.LocalShowThumbnailPills
import com.drdisagree.teledrive.presentation.components.LocalAndroidLayout
import com.drdisagree.teledrive.presentation.components.SessionBrokenDialog
import com.drdisagree.teledrive.presentation.components.UpdateDialog
import com.drdisagree.teledrive.presentation.navigation.AppNavHost
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarHeight
import com.drdisagree.teledrive.presentation.navigation.bottomStackContentInset
import com.drdisagree.teledrive.presentation.navigation.Route
import com.drdisagree.teledrive.presentation.navigation.TopLevelDestination
import com.drdisagree.teledrive.presentation.navigation.navigateOnce
import com.drdisagree.teledrive.presentation.platform.LocalAppVersion
import com.drdisagree.teledrive.presentation.platform.LocalUrlOpener
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import com.drdisagree.teledrive.presentation.theme.systemDarkTheme
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import com.drdisagree.teledrive.presentation.common.platformConfiguration

@Composable
fun TeleDriveApp(
    pendingShare: PendingShare,
    notificationDestination: String? = null,
    onDestinationHandled: () -> Unit = {},
    // vc238 (Android): the mini-player overlay. [miniPlayerVisible]
    // drives the dynamic bottom content inset; [miniPlayer] is
    // composed as an overlay ABOVE the permanent nav pill inside
    // the same bottom stack (never in a Column below the app, which
    // inverted the stack and made the nav jump). The slot receives
    // whether the nav pill is currently visible so it can sit 8dp
    // above the pill, or at inset+12dp on nav-hidden screens.
    // Desktop passes neither and is unchanged.
    miniPlayerVisible: Boolean = false,
    // vc273 (Android island): reports whether the current
    // route is Transfers, so the island never offers a dead
    // "Open Transfers" while he is already there. Desktop
    // passes nothing and is unchanged.
    onTransfersRouteChanged: (Boolean) -> Unit = {},
    miniPlayer: @Composable BoxScope.(navVisible: Boolean) -> Unit = {},
    viewModel: AppViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onAppStopped()
                Lifecycle.Event.ON_START -> viewModel.onAppStarted()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val darkTheme = when (state.theme) {
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
        AppTheme.SYSTEM -> systemDarkTheme()
    }

    val pendingUpdate by viewModel.pendingUpdate.collectAsStateWithLifecycle()
    val sessionBroken by viewModel.sessionBroken.collectAsStateWithLifecycle()
    val urlOpener = LocalUrlOpener.current

    val systemLocaleList = LocalLocaleList.current
    val targetLocaleList = remember(state.language, systemLocaleList) {
        when (state.language) {
            AppLanguage.SYSTEM -> systemLocaleList
            AppLanguage.ENGLISH -> LocaleList(Locale("en"))
            AppLanguage.RUSSIAN -> LocaleList(Locale("ru"))
            AppLanguage.PORTUGUESE_BR -> LocaleList(Locale("pt-BR"))
            AppLanguage.CHINESE_SIMPLIFIED -> LocaleList(Locale("zh-CN"))
            AppLanguage.SPANISH -> LocaleList(Locale("es"))
        }
    }

    val systemDefault = remember { java.util.Locale.getDefault() }
    val configuration = platformConfiguration()
    remember(state.language, configuration) {
        java.util.Locale.setDefault(
            when (state.language) {
                AppLanguage.SYSTEM -> systemDefault
                AppLanguage.ENGLISH -> java.util.Locale.forLanguageTag("en")
                AppLanguage.RUSSIAN -> java.util.Locale.forLanguageTag("ru")
                AppLanguage.PORTUGUESE_BR -> java.util.Locale.forLanguageTag("pt-BR")
                AppLanguage.CHINESE_SIMPLIFIED -> java.util.Locale.forLanguageTag("zh-CN")
                AppLanguage.SPANISH -> java.util.Locale.forLanguageTag("es")
            }
        )
        true
    }

    TeleDriveTheme(
        darkTheme = darkTheme,
        dynamicColor = state.dynamicColor,
        accentColor = state.accentColor,
        accentLevel = state.accentLevel
    ) {
        CompositionLocalProvider(
            (LocalLocaleList as ProvidableCompositionLocal<LocaleList>) provides targetLocaleList,
            LocalCompactLayout provides state.compactLayout,
            LocalShowThumbnailPills provides state.showThumbnailPills
        ) {
            when {
                state.loading -> LoadingState()
                state.locked -> LockScreen(onUnlocked = viewModel::unlock)
                else -> MainScaffold(
                    pendingShare = pendingShare,
                    onboardingComplete = state.onboardingComplete,
                    lastSection = state.lastSection,
                    lastFilesFolderId = state.lastFilesFolderId,
                    seedViewMode = state.viewMode,
                    seedGridSize = state.gridSize,
                    onSectionChanged = viewModel::rememberSection,
                    notificationDestination = notificationDestination,
                    onDestinationHandled = onDestinationHandled,
                    onUpdateRequested = { viewModel.checkForUpdate(force = true) },
                    driveMissing = viewModel.driveMissing,
                    miniPlayerVisible = miniPlayerVisible,
                    onTransfersRouteChanged = onTransfersRouteChanged,
                    miniPlayer = miniPlayer
                )
            }
            if (sessionBroken) {
                SessionBrokenDialog(onSignInAgain = viewModel::resetSession)
            }
            // vc275 (Note 6): a sync prune announces itself; the
            // files are in Trash and restorable, never silently gone.
            var removalNoticeCount by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) {
                viewModel.removalNotices.collect { count ->
                    removalNoticeCount = count
                }
            }
            if (removalNoticeCount > 0 && !state.loading && !state.locked) {
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = {
                        removalNoticeCount = 0
                        viewModel.acknowledgeRemovalNotices()
                    },
                    title = { Text("Files moved to Trash") },
                    text = {
                        Text(
                            "$removalNoticeCount file(s) were removed " +
                                "because they are no longer in Telegram. " +
                                "They are in Trash — review and restore " +
                                "them from there if this was wrong."
                        )
                    },
                    confirmButton = {
                        androidx.compose.material3.TextButton(
                            onClick = { removalNoticeCount = 0 }
                        ) { Text("OK") }
                    }
                )
            }
            pendingUpdate?.takeIf { !state.loading && !state.locked }?.let { release ->
                UpdateDialog(
                    currentVersion = LocalAppVersion.current,
                    onOpenUrl = urlOpener::open,
                    release = release,
                    onDownload = {
                        viewModel.dismissUpdate()
                        urlOpener.open(release.pageUrl)
                    },
                    onDismiss = viewModel::dismissUpdate
                )
            }
        }
    }
}

@Composable
private fun MainScaffold(
    pendingShare: PendingShare,
    onboardingComplete: Boolean,
    lastSection: String?,
    lastFilesFolderId: String?,
    seedViewMode: com.drdisagree.teledrive.domain.model.ViewMode,
    seedGridSize: Int,
    onSectionChanged: (String) -> Unit,
    notificationDestination: String?,
    onDestinationHandled: () -> Unit,
    onUpdateRequested: () -> Unit,
    driveMissing: Flow<Unit>,
    miniPlayerVisible: Boolean = false,
    onTransfersRouteChanged: (Boolean) -> Unit = {},
    miniPlayer: @Composable BoxScope.(navVisible: Boolean) -> Unit = {}
) {
    // vc249 guardian: seed chosen layout from loaded prefs before any
    // Files composition, so cold-start first paint never flips GRID->chosen.
    remember(seedViewMode, seedGridSize) {
        com.drdisagree.teledrive.presentation.files.FilesViewModel.lastViewMode = seedViewMode
        com.drdisagree.teledrive.presentation.files.FilesViewModel.lastGridSize = seedGridSize
        true
    }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val onTransfersRoute = backStackEntry?.destination
        ?.hasRoute(Route.Transfers::class) == true
    LaunchedEffect(onTransfersRoute) {
        onTransfersRouteChanged(onTransfersRoute)
    }

    val isTopLevel = TopLevelDestination.entries.any { destination ->
        destination.matches(backStackEntry)
    }
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    // Android intentionally keeps the floating bottom navigation in both orientations.
    // The adaptive width class can transiently report medium/expanded after the video
    // player forces an orientation change; switching to a rail here creates a mixed
    // portrait layout. Desktop retains its existing adaptive navigation rail.
    val useRail = !LocalAndroidLayout.current &&
            windowSizeClass.isWidthAtLeastBreakpoint(
                WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND
            )

    // vc235 item 20: reopen where he left off (section + Files folder),
    // read once from the first loaded preferences; later changes are
    // written back continuously below and never move the live stack.
    // vc249: Home is always the start entry. Making the restored section
    // the sole start entry left nothing underneath it: back could not pop,
    // the bottom bar hid for non-bar sections, and popUpTo(Home) failed —
    // a dead screen needing force stop. Restore is pushed ON TOP of Home
    // once, only on a fresh stack (exactly [Home]); an Android-restored
    // saved stack is left untouched.
    val startDestination: Route = remember {
        if (!onboardingComplete) Route.Onboarding else Route.Home
    }
    val restoredDestination: Route? = remember {
        if (!onboardingComplete) null else when (lastSection) {
            "FILES" -> Route.Files(folderId = lastFilesFolderId)
            "GALLERY" -> Route.Gallery()
            "HOME", null -> null
            else -> TopLevelDestination.entries
                .firstOrNull { it.name == lastSection }?.route
        }
    }
    var restoreDecided by remember { mutableStateOf(restoredDestination == null) }
    LaunchedEffect(Unit) {
        val target = restoredDestination ?: return@LaunchedEffect
        val graphReady = withTimeoutOrNull(NAV_READY_TIMEOUT_MS.milliseconds) {
            while (navController.currentBackStackEntry == null) delay(NAV_READY_POLL_MS.milliseconds)
            true
        } == true
        if (!graphReady) { restoreDecided = true; return@LaunchedEffect }
        val stack = navController.currentBackStack.value
        when {
            stack.size == 1 &&
                navController.currentDestination?.hasRoute(Route.Home::class) == true ->
                navController.navigate(target)
            stack.size == 1 -> {
                // Sole non-Home restored stack (process death / upgrade):
                // rebuild as [Home, restored] so back always works.
                navController.navigate(Route.Home) { popUpTo(0) { inclusive = true } }
                navController.navigate(target)
            }
            else -> Unit // real saved stack, leave untouched
        }
        restoreDecided = true
    }

    LaunchedEffect(backStackEntry, restoreDecided) {
        if (!restoreDecided) return@LaunchedEffect
        TopLevelDestination.entries
            .firstOrNull { it.matches(backStackEntry) }
            ?.let { onSectionChanged(it.name) }
    }

    LaunchedEffect(Unit) {
        driveMissing.collect {
            val graphReady = withTimeoutOrNull(NAV_READY_TIMEOUT_MS.milliseconds) {
                while (navController.currentBackStackEntry == null) delay(NAV_READY_POLL_MS.milliseconds)
                true
            } == true
            if (graphReady) navController.navigate(Route.Channels)
        }
    }

    LaunchedEffect(onboardingComplete) {
        if (onboardingComplete) return@LaunchedEffect
        val graphReady = withTimeoutOrNull(NAV_READY_TIMEOUT_MS.milliseconds) {
            while (navController.currentBackStackEntry == null) delay(NAV_READY_POLL_MS.milliseconds)
            true
        } == true
        if (!graphReady) return@LaunchedEffect
        if (navController.currentDestination?.hasRoute(Route.Onboarding::class) == true) {
            return@LaunchedEffect
        }
        navController.navigate(Route.Onboarding) { popUpTo(0) { inclusive = true } }
    }

    LaunchedEffect(notificationDestination, onboardingComplete) {
        val target = notificationDestination ?: return@LaunchedEffect
        if (!onboardingComplete) return@LaunchedEffect

        val graphReady = withTimeoutOrNull(NAV_READY_TIMEOUT_MS.milliseconds) {
            while (navController.currentBackStackEntry == null) delay(NAV_READY_POLL_MS.milliseconds)
            true
        } == true
        if (!graphReady) return@LaunchedEffect

        // vc200 Item 8: "preview:<fileId>" (the mini-player's tap) opens
        // the full player for that file; the plain destinations below are
        // the notification routes, unchanged.
        if (target.startsWith(NotificationDestinations.PREVIEW_PREFIX)) {
            val fileId = target.removePrefix(NotificationDestinations.PREVIEW_PREFIX)
            if (fileId.isNotEmpty()) {
                // vc238 item 6: reopen walks the original queue when it is
                // still remembered (Videos-only stays Videos-only); the
                // bare fallback fails closed in PreviewViewModel.
                // vc273 point 15: repeated island title taps must
                // never stack duplicate full players (each duplicate
                // is another surface owner for the same player).
                // launchSingleTop reuses the top preview destination.
                navController.navigate(
                    com.drdisagree.teledrive.presentation.preview.PreviewQueueMemory
                        .recall(fileId)?.routeFor(fileId)
                        ?: Route.Preview(fileId = fileId)
                ) {
                    launchSingleTop = true
                }
            }
            onDestinationHandled()
            return@LaunchedEffect
        }

        when (target) {
            NotificationDestinations.TRANSFERS -> navController.navigate(Route.Transfers)
            NotificationDestinations.FILES -> navController.navigate(Route.Files())
            NotificationDestinations.NOTE -> navController.navigate(
                Route.NoteEditor(sharedText = pendingShare.text.value)
            )

            NotificationDestinations.UPDATE -> onUpdateRequested()

            else -> Unit
        }
        onDestinationHandled()
    }

    if (useRail && isTopLevel) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                TopLevelDestination.entries.forEach { destination ->
                    val selected = destination.matches(backStackEntry)
                    NavigationRailItem(
                        selected = selected,
                        onClick = { if (!selected) navigateTopLevel(navController, destination) },
                        icon = {
                            Icon(
                                if (selected) destination.selectedIcon else destination.icon,
                                contentDescription = stringResource(destination.labelRes)
                            )
                        },
                        label = { Text(stringResource(destination.labelRes)) }
                    )
                }
            }
            AppNavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(WindowInsets.systemBars.only(WindowInsetsSides.Start)),
                verticalTabMotion = true
            )
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            var navSlots by remember { mutableStateOf(emptyMap<Int, DpRect>()) }
            val bottomDestinations = remember {
                TopLevelDestination.entries.filter { it.showInBottomBar }
            }
            val topLevelIndex = bottomDestinations.indexOfFirst { destination ->
                destination.matches(backStackEntry)
            }
            val navVisible = topLevelIndex >= 0
            // vc238: dynamic bottom inset — nav pill (permanent,
            // never moves) + mini-player overlay above it. Content,
            // selection bar and snackbars read this through
            // LocalBottomBarInset and stack clear of both. With no
            // mini-player the values are the pre-vc238 ones.
            CompositionLocalProvider(
                LocalBottomBarHeight provides bottomStackContentInset(
                    navVisible = navVisible,
                    miniVisible = miniPlayerVisible
                )
            ) {
                // vc271 guardian fix: ONE reserve owner. The
                // Android shell (MainActivity Column) already
                // reserves the island height in layout flow;
                // this shared 54dp padding double-reserved it
                // (blank band under the pill, and it stayed
                // when hide-in-landscape hid the island).
                // Content gets no island padding here, on any
                // platform.
                AppNavHost(
                    navController = navController,
                    startDestination = startDestination,
                    modifier = Modifier.fillMaxSize()
                )
            }
            var selectedNavIndex by remember { mutableIntStateOf(0) }
            LaunchedEffect(topLevelIndex) {
                if (topLevelIndex >= 0) selectedNavIndex = topLevelIndex
            }
            AnimatedVisibility(
                visible = navVisible,
                enter = slideInVertically(barSlideSpec()) { height -> height } +
                        fadeIn(tween(BAR_SLIDE_MS)),
                exit = slideOutVertically(barSlideSpec()) { height -> height } +
                        fadeOut(tween(BAR_SLIDE_MS)),
                modifier = Modifier.align(Alignment.BottomCenter)
            ) {
                FloatingNavigationBar(
                    entries = bottomDestinations,
                    selectedIndex = selectedNavIndex,
                    onNavigate = { navigateTopLevel(navController, it) },
                    slots = navSlots,
                    onSlotMeasured = { index, slot ->
                        if (navSlots[index] != slot) navSlots = navSlots + (index to slot)
                    }
                )
            }
            // vc238: mini-player overlay in the same bottom stack,
            // above the nav pill. The app content behind it never
            // resizes, so the nav pill cannot jump when it appears.
            miniPlayer(navVisible)
        }
    }
}

/** A single pill slides between items instead of each item drawing its own indicator. */
@Composable
private fun FloatingNavigationBar(
    entries: List<TopLevelDestination>,
    selectedIndex: Int,
    onNavigate: (TopLevelDestination) -> Unit,
    slots: Map<Int, DpRect>,
    onSlotMeasured: (Int, DpRect) -> Unit
) {
    val density = LocalDensity.current
    val selectedSlot = slots[selectedIndex]

    val pillX by animateDpAsState(
        targetValue = selectedSlot?.left ?: 0.dp,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "pillX"
    )
    val pillWidth by animateDpAsState(
        targetValue = selectedSlot?.width ?: 0.dp,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "pillWidth"
    )

    Surface(
        shape = RoundedCornerShape(BAR_CORNER),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 1.dp,
        // vc273 point 5: soft shadow that follows the pill
        // shape; 6dp read as a hard box halo on white.
        shadowElevation = 3.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = BAR_MARGIN, vertical = BAR_MARGIN)
            .testTag("nav-pill")
    ) {
        Box(
            modifier = Modifier
                .height(BAR_HEIGHT)
                .padding(horizontal = BAR_PADDING),
            contentAlignment = Alignment.CenterStart
        ) {
            if (selectedSlot != null) {
                Box(
                    modifier = Modifier
                        .offset(x = pillX)
                        .width(pillWidth)
                        .height(PILL_HEIGHT)
                        .background(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = CircleShape
                        )
                )
            }
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                entries.forEachIndexed { index, destination ->
                    NavigationPillItem(
                        destination = destination,
                        selected = index == selectedIndex,
                        compact = entries.size > 4,
                        onClick = { if (index != selectedIndex) onNavigate(destination) },
                        modifier = Modifier.onGloballyPositioned { coordinates ->
                            val left = with(density) {
                                coordinates.positionInParent().x.toDp()
                            }
                            val width = with(density) { coordinates.size.width.toDp() }
                            onSlotMeasured(index, DpRect(left, width))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun NavigationPillItem(
    destination: TopLevelDestination,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        label = "navItemColor"
    )
    Row(
        modifier = modifier
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = ITEM_PADDING, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedVisibility(
            visible = selected || compact,
            enter = expandHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) +
                    fadeIn(spring(stiffness = Spring.StiffnessMediumLow)),
            exit = shrinkHorizontally(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (selected) destination.selectedIcon else destination.icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
        }
        if (!compact || selected) Text(
            text = stringResource(destination.labelRes),
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1
        )
    }
}

/** One spec for both directions so the bar leaves exactly the way it arrives. */
private fun barSlideSpec() = tween<IntOffset>(
    durationMillis = BAR_SLIDE_MS,
    easing = FastOutSlowInEasing
)

private val BAR_CORNER = 32.dp
private val BAR_MARGIN = 12.dp
private val BAR_HEIGHT = 64.dp
private val PILL_HEIGHT = 44.dp
private val BAR_PADDING = (BAR_HEIGHT - PILL_HEIGHT) / 2
private val ITEM_PADDING = 12.dp

private fun TopLevelDestination.matches(entry: NavBackStackEntry?): Boolean {
    val currentEntry = entry ?: return false
    val current = currentEntry.destination
    return when (val target = route) {
        is Route.Collection ->
            current.hasRoute(Route.Collection::class) &&
                    runCatching {
                        currentEntry.toRoute<Route.Collection>().type == target.type
                    }.getOrDefault(false)

        else -> current.hasRoute(target::class)
    }
}

private fun navigateTopLevel(
    navController: NavHostController,
    destination: TopLevelDestination
) {
    navController.navigateOnce(destination.route) {
        // vc261 section-switch heaviness: save the section being
        // left and restore the one being entered, so switching
        // sections does not destroy and rebuild each screen (and
        // its list state) from scratch every time. Home keeps the
        // old inclusive pop — restoring into Home could resurrect
        // the popped stack above it.
        if (destination.route == Route.Home) {
            popUpTo(Route.Home) { inclusive = true }
        } else {
            popUpTo(Route.Home) { saveState = true }
            // Collection types share one destination; restoring
            // could resurrect a different collection's saved
            // entry over the one asked for, so they stay fresh.
            restoreState = destination.route !is Route.Collection
        }
        launchSingleTop = true
    }
}

private const val BAR_SLIDE_MS = 450

private const val NAV_READY_TIMEOUT_MS = 5_000L
private const val NAV_READY_POLL_MS = 50L
