package com.aquacontrol.app

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.aquacontrol.app.ui.theme.AquaPrimary
import com.aquacontrol.app.ui.theme.DarkBackground
import com.aquacontrol.app.ui.theme.DarkSurface

sealed class Screen(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    object Home : Screen("home", "热水控制", Icons.Default.Home)
    object Music : Screen("music", "音乐", Icons.Default.MusicNote)
    object Search : Screen("search", "搜索", Icons.Default.MusicNote)
    object Player : Screen("player", "播放器", Icons.Default.MusicNote)
}

@Composable
fun AppNavigation(
    onToggleWater: () -> Unit,
    onToggleVoice: () -> Unit,
    onDisconnect: () -> Unit,
    onScan: () -> Unit
) {
    val navController = rememberNavController()
    val musicVm: MusicViewModel = androidx.lifecycle.viewmodel.compose.viewModel()

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    // 底部导航栏显示的页面
    val bottomBarScreens = listOf(Screen.Home, Screen.Music)
    val showBottomBar = currentDestination?.route in bottomBarScreens.map { it.route }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = DarkSurface,
                    contentColor = AquaPrimary
                ) {
                    bottomBarScreens.forEach { screen ->
                        val selected = currentDestination?.hierarchy?.any { it.route == screen.route } == true
                        NavigationBarItem(
                            icon = {
                                Icon(
                                    screen.icon,
                                    contentDescription = screen.title,
                                    tint = if (selected) AquaPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            label = {
                                Text(
                                    screen.title,
                                    color = if (selected) AquaPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            },
                            selected = selected,
                            onClick = {
                                navController.navigate(screen.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = AquaPrimary.copy(alpha = 0.1f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(innerPadding),
            enterTransition = {
                when (initialState.destination.route) {
                    Screen.Player.route -> slideInVertically(
                        initialOffsetY = { it },
                        animationSpec = tween(400)
                    ) + fadeIn(animationSpec = tween(400))
                    else -> slideInHorizontally(
                        initialOffsetX = { it },
                        animationSpec = tween(300)
                    ) + fadeIn(animationSpec = tween(300))
                }
            },
            exitTransition = {
                when (targetState.destination.route) {
                    Screen.Player.route -> slideOutVertically(
                        targetOffsetY = { -it },
                        animationSpec = tween(400)
                    ) + fadeOut(animationSpec = tween(400))
                    else -> slideOutHorizontally(
                        targetOffsetX = { -it },
                        animationSpec = tween(300)
                    ) + fadeOut(animationSpec = tween(300))
                }
            },
            popEnterTransition = {
                slideInHorizontally(
                    initialOffsetX = { -it },
                    animationSpec = tween(300)
                ) + fadeIn(animationSpec = tween(300))
            },
            popExitTransition = {
                slideOutHorizontally(
                    targetOffsetX = { it },
                    animationSpec = tween(300)
                ) + fadeOut(animationSpec = tween(300))
            }
        ) {
            composable(Screen.Home.route) {
                HomeScreen(
                    onGoMusic = { navController.navigate(Screen.Music.route) },
                    onToggleWater = onToggleWater,
                    onToggleVoice = onToggleVoice,
                    onDisconnect = onDisconnect,
                    onScan = onScan
                )
            }

            composable(Screen.Music.route) {
                MusicScreen(
                    vm = musicVm,
                    onSearch = { navController.navigate(Screen.Search.route) },
                    onOpenPlayer = { navController.navigate(Screen.Player.route) }
                )
            }

            composable(Screen.Search.route) {
                SearchScreen(
                    vm = musicVm,
                    onBack = { navController.popBackStack() }
                )
            }

            composable(
                Screen.Player.route,
                enterTransition = {
                    slideInVertically(
                        initialOffsetY = { it },
                        animationSpec = tween(400)
                    ) + fadeIn(animationSpec = tween(400))
                },
                exitTransition = {
                    slideOutVertically(
                        targetOffsetY = { it },
                        animationSpec = tween(400)
                    ) + fadeOut(animationSpec = tween(400))
                }
            ) {
                PlayerScreen(
                    vm = musicVm,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}
