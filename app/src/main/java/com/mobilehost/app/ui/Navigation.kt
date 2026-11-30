package com.mobilehost.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.mobilehost.app.feature.analytics.AnalyticsScreen
import com.mobilehost.app.feature.backups.BackupsScreen
import com.mobilehost.app.feature.dashboard.DashboardScreen
import com.mobilehost.app.feature.databases.DatabasesScreen
import com.mobilehost.app.feature.diagnostics.DiagnosticsScreen
import com.mobilehost.app.feature.domains.DomainsScreen
import com.mobilehost.app.feature.files.FileManagerScreen
import com.mobilehost.app.feature.gateway.GatewayScreen
import com.mobilehost.app.feature.logs.LogsScreen
import com.mobilehost.app.feature.onboarding.OnboardingScreen
import com.mobilehost.app.feature.projects.CreateProjectScreen
import com.mobilehost.app.feature.projects.ProjectDetailsScreen
import com.mobilehost.app.feature.projects.ProjectsScreen
import com.mobilehost.app.feature.runtimes.RuntimesScreen
import com.mobilehost.app.feature.security.SecurityScreen
import com.mobilehost.app.feature.settings.SettingsScreen

object Routes {
    const val ONBOARDING = "onboarding"
    const val DASHBOARD = "dashboard"
    const val PROJECTS = "projects"
    const val CREATE_PROJECT = "projects/create"
    const val PROJECT_DETAILS = "projects/{projectId}"
    const val FILES = "files/{projectId}"
    const val RUNTIMES = "runtimes"
    const val DATABASES = "databases"
    const val GATEWAY = "gateway"
    const val DOMAINS = "domains"
    const val SECURITY = "security"
    const val ANALYTICS = "analytics"
    const val LOGS = "logs"
    const val BACKUPS = "backups"
    const val SETTINGS = "settings"
    const val DIAGNOSTICS = "diagnostics"
    const val MORE = "more"

    fun projectDetails(projectId: String) = "projects/$projectId"
    fun files(projectId: String) = "files/$projectId"
}

private data class TopDest(val route: String, val label: String, val icon: ImageVector)

private val bottomDests = listOf(
    TopDest(Routes.DASHBOARD, "Dashboard", Icons.Filled.Home),
    TopDest(Routes.PROJECTS, "Websites", Icons.Filled.Web),
    TopDest(Routes.ANALYTICS, "Analytics", Icons.Filled.Analytics),
    TopDest(Routes.MORE, "More", Icons.Filled.MoreHoriz)
)

@Composable
fun MobileHostNavHost() {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = currentRoute != Routes.ONBOARDING

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    bottomDests.forEach { dest ->
                        val selected = backStack?.destination?.hierarchy
                            ?.any { it.route == dest.route } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(dest.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(dest.icon, contentDescription = dest.label) },
                            label = {
                                Text(
                                    dest.label,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.surfaceVariant,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.ONBOARDING,
            modifier = Modifier.padding(padding)
        ) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(onDone = {
                    navController.navigate(Routes.DASHBOARD) {
                        popUpTo(Routes.ONBOARDING) { inclusive = true }
                    }
                })
            }
            composable(Routes.DASHBOARD) {
                DashboardScreen(
                    onAddWebsite = { navController.navigate(Routes.CREATE_PROJECT) },
                    onOpenWebsites = { navController.navigate(Routes.PROJECTS) },
                    onOpenLogs = { navController.navigate(Routes.LOGS) },
                    onOpenGateway = { navController.navigate(Routes.GATEWAY) },
                    onOpenFiles = { navController.navigate(Routes.PROJECTS) }
                )
            }
            composable(Routes.PROJECTS) {
                ProjectsScreen(
                    onAdd = { navController.navigate(Routes.CREATE_PROJECT) },
                    onOpen = { id -> navController.navigate(Routes.projectDetails(id)) }
                )
            }
            composable(Routes.CREATE_PROJECT) {
                CreateProjectScreen(
                    onBack = { navController.popBackStack() },
                    onCreated = { id ->
                        navController.popBackStack()
                        navController.navigate(Routes.projectDetails(id))
                    }
                )
            }
            composable(
                Routes.PROJECT_DETAILS,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { entry ->
                ProjectDetailsScreen(
                    projectId = entry.arguments?.getString("projectId") ?: "",
                    onBack = { navController.popBackStack() },
                    onOpenFiles = { id -> navController.navigate(Routes.files(id)) },
                    onOpenLogs = { navController.navigate(Routes.LOGS) }
                )
            }
            composable(
                Routes.FILES,
                arguments = listOf(navArgument("projectId") { type = NavType.StringType })
            ) { entry ->
                FileManagerScreen(
                    projectId = entry.arguments?.getString("projectId") ?: "",
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Routes.RUNTIMES) { RuntimesScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.DATABASES) { DatabasesScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.GATEWAY) { GatewayScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.DOMAINS) { DomainsScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.SECURITY) { SecurityScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.ANALYTICS) { AnalyticsScreen() }
            composable(Routes.LOGS) { LogsScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.BACKUPS) { BackupsScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.SETTINGS) { SettingsScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.DIAGNOSTICS) { DiagnosticsScreen(onBack = { navController.popBackStack() }) }
            composable(Routes.MORE) {
                MoreScreen(
                    items = listOf(
                        MoreItem("Runtime Manager", Icons.Filled.Memory, Routes.RUNTIMES),
                        MoreItem("Database Manager", Icons.Filled.Storage, Routes.DATABASES),
                        MoreItem("Gateway Manager", Icons.Filled.VpnKey, Routes.GATEWAY),
                        MoreItem("Domain Manager", Icons.Filled.Language, Routes.DOMAINS),
                        MoreItem("Security Center", Icons.Filled.Security, Routes.SECURITY),
                        MoreItem("Server Logs", Icons.Filled.Terminal, Routes.LOGS),
                        MoreItem("Backup Manager", Icons.Filled.Backup, Routes.BACKUPS),
                        MoreItem("File Manager", Icons.Filled.Folder, Routes.PROJECTS),
                        MoreItem("Server (Diagnostics)", Icons.Filled.Dns, Routes.DIAGNOSTICS),
                        MoreItem("Settings", Icons.Filled.Settings, Routes.SETTINGS)
                    ),
                    onOpen = { route -> navController.navigate(route) }
                )
            }
        }
    }
}

data class MoreItem(val label: String, val icon: ImageVector, val route: String)
