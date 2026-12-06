package com.subspace.stickercreator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.ui.common.LocalDoubleTapReset
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.subspace.stickercreator.ui.burst.BurstScreen
import com.subspace.stickercreator.ui.capture.CaptureScreen
import com.subspace.stickercreator.ui.capture.CropScreen
import com.subspace.stickercreator.ui.editor.EditorScreen
import com.subspace.stickercreator.ui.home.HomeScreen
import com.subspace.stickercreator.ui.scan.ScanScreen
import com.subspace.stickercreator.ui.theme.StickerTheme
import org.opencv.android.OpenCVLoader

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val openCvReady = OpenCVLoader.initLocal()
        setContent {
            StickerTheme {
                val prefs by AppPrefs.get(this).settings.collectAsState()
                CompositionLocalProvider(LocalDoubleTapReset provides prefs.doubleTapReset) {
                    if (openCvReady) AppNav() else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("OpenCV failed to load on this device.")
                    }
                }
            }
        }
    }
}

@Composable
private fun AppNav() {
    val nav = rememberNavController()
    val openEditor: (String) -> Unit = { id ->
        nav.navigate("editor/$id") { popUpTo("home") }
    }
    // New photo / import: crop first, then the editor.
    val openCrop: (String) -> Unit = { id ->
        nav.navigate("crop/$id") { popUpTo("home") }
    }
    NavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                onQuickPhoto = { nav.navigate("capture") },
                onOpenProject = openEditor,
                onImported = openCrop,
                onScan = { nav.navigate("scan/new?fromEditor=false") },
                onBurst = { nav.navigate("burst") },
            )
        }
        composable("capture") {
            CaptureScreen(onCreated = openCrop, onBack = { nav.popBackStack() })
        }
        composable("burst") {
            BurstScreen(onDone = openCrop, onBack = { nav.popBackStack() })
        }
        composable("crop/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            CropScreen(projectId = entry.arguments?.getString("id").orEmpty(), onDone = openEditor)
        }
        composable(
            "scan/{id}?fromEditor={fromEditor}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("fromEditor") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val fromEditor = entry.arguments?.getBoolean("fromEditor") == true
            ScanScreen(
                projectId = entry.arguments?.getString("id") ?: "new",
                // Opened from the editor: go back to it (it reloads the improved image).
                onFinished = { id -> if (fromEditor) nav.popBackStack() else openEditor(id) },
                onBack = { nav.popBackStack() },
            )
        }
        composable("editor/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            EditorScreen(
                projectId = entry.arguments?.getString("id").orEmpty(),
                onBack = { nav.popBackStack() },
                onAddShots = { id -> nav.navigate("scan/$id?fromEditor=true") },
                // a project made from an element: on top, back returns to this one
                onOpenProject = { id -> nav.navigate("editor/$id") },
            )
        }
    }
}
