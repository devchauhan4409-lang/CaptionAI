package com.captionai.app.ui

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.captionai.app.CaptionAiApp
import com.captionai.app.domain.model.ProjectStatus
import com.captionai.app.ui.navigation.NavRoutes
import com.captionai.app.ui.screens.editor.EditorScreen
import com.captionai.app.ui.screens.export.ExportScreen
import com.captionai.app.ui.screens.home.HomeScreen
import com.captionai.app.ui.screens.processing.ProcessingScreen
import com.captionai.app.ui.screens.settings.SettingsScreen
import com.captionai.app.ui.screens.upload.UploadScreen

@Composable
fun CaptionAiNavHost(app: CaptionAiApp) {
    val navController = rememberNavController()

    NavHost(
        navController = navController,
        startDestination = NavRoutes.HOME
    ) {
        composable(NavRoutes.HOME) {
            HomeScreen(
                app = app,
                onNewProject = { navController.navigate(NavRoutes.UPLOAD) },
                onOpenProject = { project ->
                    val route = when {
                        project.segments.isNotEmpty() || project.status == ProjectStatus.READY || project.status == ProjectStatus.EXPORTED ->
                            NavRoutes.editor(project.id)
                        else -> NavRoutes.processing(project.id)
                    }
                    navController.navigate(route)
                },
                onOpenSettings = { navController.navigate(NavRoutes.SETTINGS) }
            )
        }

        composable(NavRoutes.UPLOAD) {
            UploadScreen(
                app = app,
                onBack = { navController.popBackStack() },
                onStartProcessing = { projectId ->
                    navController.navigate(NavRoutes.processing(projectId)) {
                        popUpTo(NavRoutes.HOME)
                    }
                }
            )
        }

        composable(
            route = NavRoutes.PROCESSING,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType })
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getString("projectId") ?: return@composable
            ProcessingScreen(
                app = app,
                projectId = projectId,
                onCompleted = { id ->
                    navController.navigate(NavRoutes.editor(id)) {
                        popUpTo(NavRoutes.HOME)
                    }
                },
                onCancelToHome = {
                    navController.popBackStack(NavRoutes.HOME, inclusive = false)
                }
            )
        }

        composable(
            route = NavRoutes.EDITOR,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType })
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getString("projectId") ?: return@composable
            EditorScreen(
                app = app,
                projectId = projectId,
                onBack = { navController.popBackStack(NavRoutes.HOME, inclusive = false) },
                onExport = { id -> navController.navigate(NavRoutes.export(id)) },
                onRetryMusicMode = { id ->
                    navController.navigate(NavRoutes.processing(id)) {
                        popUpTo(NavRoutes.HOME)
                    }
                }
            )
        }

        composable(
            route = NavRoutes.EXPORT,
            arguments = listOf(navArgument("projectId") { type = NavType.StringType })
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getString("projectId") ?: return@composable
            ExportScreen(
                app = app,
                projectId = projectId,
                onBackToEditor = { navController.popBackStack() },
                onGoHome = { navController.popBackStack(NavRoutes.HOME, inclusive = false) }
            )
        }

        composable(NavRoutes.SETTINGS) {
            SettingsScreen(
                app = app,
                onBack = { navController.popBackStack() }
            )
        }
    }
}
