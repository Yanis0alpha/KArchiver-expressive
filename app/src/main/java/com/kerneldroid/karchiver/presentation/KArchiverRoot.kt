@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.kerneldroid.karchiver.presentation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.ui.draw.shadow
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kerneldroid.karchiver.R
import com.kerneldroid.karchiver.data.AppSettings
import com.kerneldroid.karchiver.data.NativeFallback
import com.kerneldroid.karchiver.data.SettingsRepository
import com.kerneldroid.karchiver.data.history.HistoryEntry
import com.kerneldroid.karchiver.presentation.browser.BrowserScreen
import com.kerneldroid.karchiver.presentation.browser.BrowserViewModel
import com.kerneldroid.karchiver.presentation.browser.SearchSettings
import com.kerneldroid.karchiver.presentation.browser.ViewMode
import com.kerneldroid.karchiver.presentation.components.NativeFallbackDialog
import com.kerneldroid.karchiver.presentation.components.LocalMenuBlurEnabled
import com.kerneldroid.karchiver.presentation.history.HistoryScreen
import com.kerneldroid.karchiver.presentation.home.HomeScreen
import com.kerneldroid.karchiver.presentation.processes.ProcessesScreen
import com.kerneldroid.karchiver.presentation.recents.RecentsScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsAboutScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsAppearanceScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsArchivesScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsCategory
import com.kerneldroid.karchiver.presentation.settings.SettingsElevationScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsFilesScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsSearchScreen
import com.kerneldroid.karchiver.presentation.settings.SettingsStorageScreen
import com.kerneldroid.karchiver.presentation.trash.TrashScreen
import java.io.File
import kotlinx.coroutines.launch

private object RootRoute {
    const val BROWSER = "browser"
    const val HOME = "home"
    const val HISTORY = "history"
    const val RECENTS = "recents"
    const val TRASH = "trash"
    const val SETTINGS = "settings"
    const val PROCESSES = "processes"
}

@Composable
fun KArchiverRoot(
    incomingFile: File? = null,
    onIncomingHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val settingsRepo = remember { SettingsRepository(context.applicationContext) }
    val settings by produceState<AppSettings?>(initialValue = null, settingsRepo) {
        settingsRepo.settings.collect { value = it }
    }
    val vm: BrowserViewModel = viewModel()
    val browserState by vm.state.collectAsStateWithLifecycle()
    val nativeFallbackActive by NativeFallback.active.collectAsStateWithLifecycle()
    val backdrop = rememberLayerBackdrop()
    val navController = rememberNavController()
    val motionScheme = MaterialTheme.motionScheme
    val recents by settingsRepo.recentFolders.collectAsStateWithLifecycle(initialValue = emptyList())
    val pinnedFolders by settingsRepo.pinnedFolders.collectAsStateWithLifecycle(initialValue = emptyList())
    var ready by remember { mutableStateOf(false) }
    var historyPrimed by remember { mutableStateOf(false) }
    var barLifted by rememberSaveable { mutableStateOf(false) }
    val drawerScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val activeTaskCount by vm.activeTaskCount.collectAsStateWithLifecycle()
    val progressTaskId by vm.progressTaskId.collectAsStateWithLifecycle()
    val storageVolumes by vm.volumes.collectAsStateWithLifecycle()
    val safGrants by vm.safGrants.collectAsStateWithLifecycle()
    val forcedSaf by vm.forcedSaf.collectAsStateWithLifecycle()
    val safAutoFallback by vm.safAutoFallback.collectAsStateWithLifecycle()
    var externalSheetFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(incomingFile, ready) {
        val file = incomingFile ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        val cacheRoot = context.cacheDir.absolutePath
        val parent = file.parentFile
        if (parent != null && parent.isDirectory && !file.absolutePath.startsWith(cacheRoot)) {
            vm.navigateTo(parent)
            navController.navigate(RootRoute.BROWSER) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
        externalSheetFile = file
        onIncomingHandled()
    }

    fun selectDestination(route: String) {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(navController.graph.startDestinationId) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    fun openHistoryEntry(entry: HistoryEntry): Boolean {
        val file = File(entry.path)
        val dir = when {
            entry.isDirectory && file.isDirectory -> file
            file.exists() -> file.parentFile
            else -> null
        }
        if (dir == null || !dir.isDirectory) return false
        haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        vm.navigateTo(dir)
        navController.navigate(RootRoute.BROWSER) {
            popUpTo(navController.graph.startDestinationId)
            launchSingleTop = true
        }
        return true
    }

    LaunchedEffect(settings) {
        val s = settings ?: return@LaunchedEffect
        vm.initialize(
            s.lastPath.takeIf { s.openLastFolder },
            s.hideHidden,
            s.defaultSort,
            if (s.defaultView == "grid") ViewMode.GRID else ViewMode.LIST,
            s.foldersFirst,
            s.rarEnabled,
            s.rarWriteEnabled,
            s.elevationMode,
            context.applicationContext,
            s.safAutoFallback,
            s.systemBrowsing
        )
        vm.syncSafPrefs(s.safAutoFallback)
        vm.setHideHidden(s.hideHidden)
        vm.setRarEnabled(s.rarEnabled)
        vm.setRarWriteEnabled(s.rarWriteEnabled)
        vm.setElevationMode(s.elevationMode)
        vm.setSystemBrowsing(s.systemBrowsing)
        vm.setAutoRefresh(s.autoRefresh)
        vm.setHistoryEnabled(s.historyEnabled)
        vm.setTrashEnabled(s.trashEnabled)
        vm.setSearchSettings(
            SearchSettings(
                searchInContent = s.searchInContent,
                searchInArchives = s.searchInArchives,
                caseSensitive = s.searchCaseSensitive,
                maxScanMb = s.searchMaxScanMb
            )
        )
        ready = true
    }

    LaunchedEffect(
        settings?.defaultSort,
        settings?.defaultAscending,
        settings?.defaultView,
        settings?.foldersFirst,
        ready
    ) {
        val s = settings ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        vm.applyExplorerPrefs(
            s.defaultSort,
            s.defaultAscending,
            if (s.defaultView == "grid") ViewMode.GRID else ViewMode.LIST,
            s.foldersFirst
        )
    }

    LaunchedEffect(Unit) {
        vm.setTempDir(context.cacheDir)
        vm.bindFavorites(settingsRepo)
    }

    LaunchedEffect(browserState.currentDir.absolutePath, ready) {
        if (ready) {
            val path = browserState.currentDir.absolutePath
            settingsRepo.setLastPath(path)
            if (historyPrimed) settingsRepo.pushRecentFolder(path)
            historyPrimed = true
        }
    }

    CompositionLocalProvider(
        LocalQuoteCopyPath provides (settings?.copyPathQuotes == true),
        LocalMenuBlurEnabled provides (settings?.blurEnabled != false)
    ) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
    val barVisible = !browserState.isSelectionMode
    NavHost(
        navController = navController,
        startDestination = RootRoute.BROWSER,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .layerBackdrop(backdrop),
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = motionScheme.defaultSpatialSpec()
            ) + fadeIn(animationSpec = motionScheme.fastEffectsSpec())
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { -it },
                animationSpec = motionScheme.defaultSpatialSpec()
            ) + fadeOut(animationSpec = motionScheme.fastEffectsSpec())
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { -it },
                animationSpec = motionScheme.defaultSpatialSpec()
            ) + fadeIn(animationSpec = motionScheme.fastEffectsSpec())
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = motionScheme.defaultSpatialSpec()
            ) + fadeOut(animationSpec = motionScheme.fastEffectsSpec())
        }
    ) {
        composable(RootRoute.BROWSER) {
            BrowserScreen(
                vm = vm,
                confirmDelete = settings?.confirmDelete != false,
                rarEnabled = settings?.rarEnabled == true,
                autoRefresh = settings?.autoRefresh == true,
                equalShapes = settings?.equalShapes == true,
                externalFile = externalSheetFile,
                onExternalHandled = { externalSheetFile = null },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted },
                onOpenSettings = { navController.navigate(RootRoute.SETTINGS) },
                blurEnabled = settings?.blurEnabled != false,
                backdrop = backdrop,
                pinnedFolders = pinnedFolders,
                onTogglePinned = { path -> drawerScope.launch { settingsRepo.togglePinnedFolder(path) } }
            )
        }
        composable(RootRoute.HOME) {
            HomeScreen(
                onOpenPath = { path ->
                    vm.navigateTo(File(path))
                    navController.navigate(RootRoute.BROWSER) {
                        popUpTo(navController.graph.startDestinationId)
                        launchSingleTop = true
                    }
                },
                onBack = { navController.popBackStack() },
                recentFolders = recents,
                appVolumes = storageVolumes,
                historyEnabled = settings?.historyEnabled != false,
                onOpenHistory = { navController.navigate(RootRoute.HISTORY) },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(RootRoute.HISTORY) {
            HistoryScreen(
                onBack = { navController.popBackStack() },
                onOpenEntry = ::openHistoryEntry,
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(RootRoute.TRASH) {
            TrashScreen(
                onBack = { navController.popBackStack() },
                elevationMode = settings?.elevationMode ?: "off",
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(RootRoute.RECENTS) {
            RecentsScreen(
                vm = vm,
                onBack = { navController.popBackStack() },
                onOpenBrowser = {
                    navController.navigate(RootRoute.BROWSER) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(RootRoute.PROCESSES) {
            ProcessesScreen(
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(RootRoute.SETTINGS) {
            SettingsScreen(
                settings = settings ?: AppSettings(),
                onBack = { navController.popBackStack() },
                onOpen = { category -> navController.navigate(category.route) },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(SettingsCategory.APPEARANCE.route) {
            SettingsAppearanceScreen(
                settings = settings ?: AppSettings(),
                repo = settingsRepo,
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(SettingsCategory.FILES.route) {
            SettingsFilesScreen(
                settings = settings ?: AppSettings(),
                repo = settingsRepo,
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(SettingsCategory.SEARCH.route) {
            SettingsSearchScreen(
                settings = settings ?: AppSettings(),
                repo = settingsRepo,
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(SettingsCategory.STORAGE.route) {
            SettingsStorageScreen(
                safAutoFallback = safAutoFallback,
                onSetSafAutoFallback = { value ->
                    drawerScope.launch {
                        settingsRepo.setSafAutoFallback(value)
                        vm.syncSafPrefs(value)
                    }
                },
                safGrants = safGrants,
                storageVolumes = storageVolumes,
                forcedSaf = forcedSaf,
                onForgetGrant = vm::forgetGrant,
                onSetForceSaf = vm::setForceSaf,
                onGrantPicked = { uri, volumeId ->
                    drawerScope.launch { vm.onTreeGranted(uri, volumeId) }
                },
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(SettingsCategory.ELEVATION.route) {
            SettingsElevationScreen(
                settings = settings ?: AppSettings(),
                repo = settingsRepo,
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(SettingsCategory.ARCHIVES.route) {
            SettingsArchivesScreen(
                settings = settings ?: AppSettings(),
                repo = settingsRepo,
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
        composable(SettingsCategory.ABOUT.route) {
            SettingsAboutScreen(
                onBack = { navController.popBackStack() },
                barLifted = barLifted,
                onToggleBar = { barLifted = !barLifted }
            )
        }
    }
    if (barVisible) {
        FloatingExpressiveBar(
            backdrop = backdrop,
            currentRoute = currentRoute,
            onSelect = ::selectDestination,
            modifier = Modifier.align(Alignment.BottomCenter),
            blurEnabled = settings?.blurEnabled != false
        )
    }
    if (nativeFallbackActive) {
        NativeFallbackDialog(onDismiss = { NativeFallback.acknowledge() })
    }
    if (activeTaskCount > 0 && progressTaskId == null && currentRoute != RootRoute.BROWSER) {
        val op = tasks.firstOrNull { it.isActive }
        if (op != null) {
            val fraction = op.fraction
            Surface(
                onClick = {
                    navController.navigate(RootRoute.BROWSER) {
                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                    vm.showProgressDialog()
                },
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 16.dp, bottom = if (barVisible) FloatingBarHeight + 12.dp else 16.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (fraction != null) {
                        CircularProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringResource(R.string.library_progress_status, op.title, (fraction * 100).toInt()),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 220.dp)
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = op.title,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 220.dp)
                        )
                    }
                }
            }
        }
    }
    }
    }
    }
}

internal val FloatingBarHeight = 88.dp

private data class FloatingBarItem(
    val route: String,
    val titleRes: Int,
    val icon: ImageVector
)

private val FloatingBarItems = listOf(
    FloatingBarItem(RootRoute.BROWSER, R.string.library_drawer_files, Icons.Filled.Folder),
    FloatingBarItem(RootRoute.HISTORY, R.string.library_drawer_history, Icons.Filled.History),
    FloatingBarItem(RootRoute.TRASH, R.string.library_drawer_trash, Icons.Filled.Delete),
    FloatingBarItem(RootRoute.SETTINGS, R.string.library_drawer_settings, Icons.Filled.Settings)
)

// Material 3 Expressive style floating navigation: frosted floating capsule with a
// real backdrop blur (Backdrop). The active destination expands a secondaryContainer pill
// to reveal its icon + label; inactive destinations stay icon-only.
@Composable
private fun FloatingExpressiveBar(
    backdrop: Backdrop,
    currentRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    blurEnabled: Boolean = true
) {
    // Floating bar: Backdrop (Kyant) — recorded NavHost layer + RenderEffect blur,
    // or a solid surface when the user disables blur in Settings.
    val barShape = RoundedCornerShape(28.dp)
    val barSurface = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (blurEnabled) 0.48f else 1f)
    Box(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .shadow(12.dp, barShape)
            .then(
                if (blurEnabled) {
                    Modifier.drawBackdrop(
                        backdrop = backdrop,
                        shape = { barShape },
                        shadow = null,
                        effects = {
                            vibrancy()
                            blur(18.dp.toPx())
                        },
                        onDrawSurface = {
                            drawRect(barSurface)
                        }
                    )
                } else {
                    Modifier.background(MaterialTheme.colorScheme.surfaceContainer)
                }
            )
            .clip(barShape)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f),
                shape = barShape
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FloatingBarItems.forEach { item ->
                val selected = currentRoute == item.route ||
                    (item.route == RootRoute.SETTINGS && currentRoute?.startsWith("${RootRoute.SETTINGS}/") == true)
                FloatingExpressiveBarItem(
                    item = item,
                    selected = selected,
                    onSelect = onSelect
                )
            }
        }
    }
}

@Composable
private fun FloatingExpressiveBarItem(
    item: FloatingBarItem,
    selected: Boolean,
    onSelect: (String) -> Unit
) {
    val motionScheme = MaterialTheme.motionScheme
    val indicatorColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "indicatorColor"
    )
    val iconTint by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = motionScheme.fastEffectsSpec(),
        label = "iconTint"
    )
    Row(
        modifier = Modifier
            .height(52.dp)
            .defaultMinSize(minWidth = 52.dp)
            .animateContentSize(animationSpec = motionScheme.defaultSpatialSpec())
            .clip(RoundedCornerShape(26.dp))
            .background(indicatorColor)
            .clickable { onSelect(item.route) }
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = stringResource(item.titleRes),
            tint = iconTint,
            modifier = Modifier.size(24.dp)
        )
        androidx.compose.animation.AnimatedVisibility(
            visible = selected,
            enter = androidx.compose.animation.fadeIn(animationSpec = motionScheme.fastEffectsSpec()) +
                androidx.compose.animation.expandHorizontally(animationSpec = motionScheme.defaultSpatialSpec()),
            exit = androidx.compose.animation.fadeOut(animationSpec = motionScheme.fastEffectsSpec()) +
                androidx.compose.animation.shrinkHorizontally(animationSpec = motionScheme.defaultSpatialSpec())
        ) {
            Text(
                text = stringResource(item.titleRes),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1
            )
        }
    }
}
