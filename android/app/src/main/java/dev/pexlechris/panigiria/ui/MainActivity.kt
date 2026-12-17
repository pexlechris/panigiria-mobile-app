package dev.pexlechris.panigiria.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.ui.screens.EditEventScreen
import dev.pexlechris.panigiria.ui.screens.EventDetailScreen
import dev.pexlechris.panigiria.ui.screens.NotificationsScreen
import dev.pexlechris.panigiria.ui.screens.ProfileScreen
import dev.pexlechris.panigiria.ui.screens.TimelineScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PanigiriaTheme { AppRoot() } }
    }

    override fun onStart() {
        super.onStart()
        // Fresh data from the server every time the app comes to the foreground.
        Graph.appScope.launch { Graph.events.refresh() }
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("timeline", "Χρονολόγιο", Icons.Outlined.CalendarMonth),
    Tab("notifications", "Ειδοποιήσεις", Icons.Outlined.Notifications),
    Tab("profile", "Προφίλ", Icons.Outlined.Person),
)

private fun NavHostController.openTab(route: String) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun AppRoot() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val queue by Graph.queue.items.collectAsStateWithLifecycle()
    val attention = queue.count { it.needsAttention }

    Scaffold(
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar {
                    tabs.forEach { tab ->
                        NavigationBarItem(
                            selected = route == tab.route,
                            onClick = { nav.openTab(tab.route) },
                            icon = {
                                BadgedBox(badge = {
                                    if (tab.route == "notifications" && attention > 0) Badge { Text("$attention") }
                                }) { Icon(tab.icon, contentDescription = null) }
                            },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = "timeline",
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable("timeline") {
                TimelineScreen(
                    onOpenEvent = { nav.navigate("event/$it") },
                    onAdd = { nav.navigate("edit") },
                    onOpenQueue = { nav.openTab("notifications") },
                    onOpenProfile = { nav.openTab("profile") },
                )
            }
            composable("notifications") {
                NotificationsScreen(
                    onReview = { nav.navigate("edit?queueId=$it") },
                    onOpenEvent = { nav.navigate("event/$it") },
                )
            }
            composable("profile") { ProfileScreen() }
            composable("event/{id}") { entry ->
                EventDetailScreen(
                    eventId = entry.arguments?.getString("id").orEmpty(),
                    onBack = { nav.popBackStack() },
                    onEdit = { nav.navigate("edit?eventId=$it") },
                )
            }
            composable(
                route = "edit?eventId={eventId}&queueId={queueId}",
                arguments = listOf(
                    navArgument("eventId") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("queueId") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                EditEventScreen(
                    eventId = entry.arguments?.getString("eventId"),
                    queueId = entry.arguments?.getString("queueId"),
                    onDone = { nav.popBackStack() },
                )
            }
        }
    }
}
