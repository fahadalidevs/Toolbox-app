package com.example.toolbox.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.toolbox.ui.batch.BatchQueueScreen
import com.example.toolbox.ui.home.HomeScreen
import com.example.toolbox.ui.result.ResultPreviewScreen
import com.example.toolbox.ui.workspace.ToolWorkspaceScreen

/** Every route of the app in one place (single source of truth for navigation + tests). */
object Routes {
    const val HOME = "home"
    const val TOOL_PATTERN = "tool/{toolId}"
    const val QUEUE = "queue"
    const val RESULT_PATTERN = "result/{jobId}"

    const val ARG_TOOL = "toolId"
    const val ARG_JOB = "jobId"

    fun tool(toolId: String) = "tool/$toolId"
    fun result(jobId: String) = "result/$jobId"
}

/**
 * The whole navigation graph:
 * `Home (tool hub)` -> `Tool workspace` -> `Batch queue` -> `Result preview`.
 */
@Composable
fun AppNavigation(
    navController: NavHostController,
    modifier: Modifier = Modifier,
    startDestination: String = Routes.HOME,
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = modifier,
    ) {
        composable(Routes.HOME) {
            HomeScreen(
                onOpenTool = { toolId -> navController.navigate(Routes.tool(toolId)) },
                onOpenQueue = { navController.navigate(Routes.QUEUE) },
                onOpenResult = { jobId -> navController.navigate(Routes.result(jobId)) },
            )
        }

        composable(
            route = Routes.TOOL_PATTERN,
            arguments = listOf(navArgument(Routes.ARG_TOOL) { type = NavType.StringType }),
        ) { entry ->
            val toolId = entry.arguments?.getString(Routes.ARG_TOOL).orEmpty()
            ToolWorkspaceScreen(
                toolId = toolId,
                onBack = { navController.popBackStack() },
                onJobQueued = {
                    navController.navigate(Routes.QUEUE) {
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(Routes.QUEUE) {
            BatchQueueScreen(
                onBack = { navController.popBackStack() },
                onOpenResult = { jobId -> navController.navigate(Routes.result(jobId)) },
                onOpenTool = { toolId -> navController.navigate(Routes.tool(toolId)) },
            )
        }

        composable(
            route = Routes.RESULT_PATTERN,
            arguments = listOf(navArgument(Routes.ARG_JOB) { type = NavType.StringType }),
        ) { entry ->
            val jobId = entry.arguments?.getString(Routes.ARG_JOB).orEmpty()
            ResultPreviewScreen(
                jobId = jobId,
                onBack = { navController.popBackStack() },
                onOpenTool = { toolId -> navController.navigate(Routes.tool(toolId)) },
            )
        }
    }
}
