package com.deniz.xagentcv.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deniz.xagentcv.AppInfo
import com.deniz.xagentcv.MainViewModel
import com.deniz.xagentcv.ui.about.AboutScreen
import com.deniz.xagentcv.ui.detect.DetectScreen
import com.deniz.xagentcv.ui.prompt.PromptScreen
import com.deniz.xagentcv.ui.theme.AppIcons
import com.deniz.xagentcv.ui.theme.Spacing
import com.deniz.xagentcv.ui.theme.XAgentTheme

/** The three screens of the bottom navigation. */
enum class Screen(val label: String) {
    DETECT("Detect"),
    PROMPT("Prompt and Actions"),
    ABOUT("About"),
}

private fun Screen.icon(): ImageVector = when (this) {
    Screen.DETECT -> AppIcons.Detect
    Screen.PROMPT -> AppIcons.Prompt
    Screen.ABOUT -> AppIcons.About
}

/** Below this window height (a phone held sideways) the navigation moves from the bottom bar to a side rail. */
private const val COMPACT_HEIGHT_DP = 480

/**
 * App shell: blue top bar titled "xAgent CV", the current screen, and the navigation
 * (bottom bar in portrait, side rail in landscape so the content keeps its height). Draws edge to edge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(vm: MainViewModel) {
    var screen by rememberSaveable { mutableStateOf(Screen.DETECT) }
    val colors = XAgentTheme.colors
    val windowHeightPx = LocalWindowInfo.current.containerSize.height
    val compactHeight = with(LocalDensity.current) { windowHeightPx.toDp() } < COMPACT_HEIGHT_DP.dp

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text(AppInfo.NAME, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    Icon(
                        AppIcons.Detect,
                        contentDescription = null,
                        tint = colors.topBarAccent,
                        modifier = Modifier.padding(start = Spacing.screen, end = Spacing.small).size(28.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.topBar,
                    scrolledContainerColor = colors.topBar,
                    titleContentColor = colors.topBarContent,
                    navigationIconContentColor = colors.topBarAccent,
                    actionIconContentColor = colors.topBarContent,
                ),
            )
        },
        bottomBar = {
            if (!compactHeight) NavigationBar {
                for (item in Screen.entries) {
                    NavigationBarItem(
                        selected = screen == item,
                        onClick = { screen = item },
                        icon = { Icon(item.icon(), contentDescription = null) },
                        label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            if (compactHeight) {
                // The Scaffold padding above already keeps clear of the system bars and the camera cutout.
                NavigationRail(windowInsets = WindowInsets(0, 0, 0, 0)) {
                    Spacer(Modifier.weight(1f))
                    for (item in Screen.entries) {
                        NavigationRailItem(
                            selected = screen == item,
                            onClick = { screen = item },
                            icon = { Icon(item.icon(), contentDescription = null) },
                            label = { Text(item.label, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (screen) {
                    Screen.DETECT -> DetectScreen(vm)
                    Screen.PROMPT -> PromptScreen(vm)
                    Screen.ABOUT -> AboutScreen()
                }
            }
        }
    }
}
