package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.engine.ArchiveKind
import com.example.ui.screens.BuildScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.KeysScreen
import com.example.ui.theme.Zip2ApkTheme
import com.example.viewmodel.MainViewModel
import kotlinx.coroutines.launch

const val ROUTE_BUILD = "build"
const val ROUTE_KEYS = "keys"
const val ROUTE_HISTORY = "history"

private data class NavDestinationItem(
  val route: String,
  val labelRes: Int,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
  val testTag: String,
)

private val Destinations =
  listOf(
    NavDestinationItem(
      route = ROUTE_BUILD,
      labelRes = R.string.nav_build,
      selectedIcon = Icons.Rounded.Build,
      unselectedIcon = Icons.Outlined.Build,
      testTag = "nav_build_tab",
    ),
    NavDestinationItem(
      route = ROUTE_KEYS,
      labelRes = R.string.nav_keys,
      selectedIcon = Icons.Rounded.Key,
      unselectedIcon = Icons.Outlined.Key,
      testTag = "nav_keys_tab",
    ),
    NavDestinationItem(
      route = ROUTE_HISTORY,
      labelRes = R.string.nav_history,
      selectedIcon = Icons.Rounded.History,
      unselectedIcon = Icons.Outlined.History,
      testTag = "nav_history_tab",
    ),
  )

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      Zip2ApkTheme {
        Zip2ApkApp()
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Zip2ApkApp(viewModel: MainViewModel = viewModel()) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val navController = rememberNavController()
  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_BUILD

  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val context = LocalContext.current

  var pendingSavePath by remember { mutableStateOf<String?>(null) }

  val openArchiveLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri?.let { viewModel.onArchiveSelected(it) }
    }

  val saveApkLauncher =
    rememberLauncherForActivityResult(
      ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
      val path = pendingSavePath
      if (uri != null && path != null) {
        viewModel.exportFileToUri(path, uri)
      }
      pendingSavePath = null
    }

  val saveZipLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
      uri ->
      val path = pendingSavePath
      if (uri != null && path != null) {
        viewModel.exportFileToUri(path, uri)
      }
      pendingSavePath = null
    }

  LaunchedEffect(uiState.statusMessage) {
    val msg = uiState.statusMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearStatusMessage()
    }
  }

  val launchSave: (String, String, Boolean) -> Unit = { path, fileName, isApk ->
    pendingSavePath = path
    if (isApk) saveApkLauncher.launch(fileName) else saveZipLauncher.launch(fileName)
  }

  val launchShare: (String, String, Boolean) -> Unit = { path, fileName, isApk ->
    scope.launch {
      val shareIntent = viewModel.createShareIntent(path, fileName, isApk)
      if (shareIntent != null) {
        context.startActivity(Intent.createChooser(shareIntent, "Share $fileName"))
      }
    }
  }

  BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
    val useRail = maxWidth >= 600.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      contentWindowInsets = WindowInsets.safeDrawing,
      snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
      topBar = {
        CenterAlignedTopAppBar(
          title = {
            Text(
              text = stringResource(R.string.app_name),
              style = MaterialTheme.typography.titleLarge,
            )
          },
          colors =
            TopAppBarDefaults.centerAlignedTopAppBarColors(
              containerColor = MaterialTheme.colorScheme.background,
              titleContentColor = MaterialTheme.colorScheme.onBackground,
            ),
        )
      },
      bottomBar = {
        if (!useRail) {
          NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            Destinations.forEach { dest ->
              val selected = currentRoute == dest.route
              NavigationBarItem(
                selected = selected,
                onClick = {
                  navController.navigate(dest.route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                  }
                },
                icon = {
                  Icon(
                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                    contentDescription = stringResource(dest.labelRes),
                  )
                },
                label = { Text(stringResource(dest.labelRes)) },
                modifier = Modifier.testTag(dest.testTag),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        if (useRail) {
          NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
            Destinations.forEach { dest ->
              val selected = currentRoute == dest.route
              NavigationRailItem(
                selected = selected,
                onClick = {
                  navController.navigate(dest.route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                  }
                },
                icon = {
                  Icon(
                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                    contentDescription = stringResource(dest.labelRes),
                  )
                },
                label = { Text(stringResource(dest.labelRes)) },
                modifier = Modifier.testTag(dest.testTag),
              )
            }
          }
        }

        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
          NavHost(
            navController = navController,
            startDestination = ROUTE_BUILD,
          ) {
            composable(ROUTE_BUILD) {
              BuildScreen(
                uiState = uiState,
                onPickArchive = {
                  openArchiveLauncher.launch(arrayOf("*/*"))
                },
                onSelectInnerApk = viewModel::selectInnerApk,
                onUpdateOptions = viewModel::updateOptions,
                onSelectSigningProfile = viewModel::selectSigningProfile,
                onBuildClick = viewModel::buildOutput,
                onSaveResult = { res ->
                  launchSave(
                    res.outputFilePath,
                    res.outputFileName,
                    res.kind != ArchiveKind.GRADLE_SOURCE,
                  )
                },
                onShareResult = { res ->
                  launchShare(
                    res.outputFilePath,
                    res.outputFileName,
                    res.kind != ArchiveKind.GRADLE_SOURCE,
                  )
                },
              )
            }
            composable(ROUTE_KEYS) {
              KeysScreen(
                profiles = uiState.signingProfiles,
                activeProfileId = uiState.activeProfileId,
                onSelectProfile = viewModel::selectSigningProfile,
                onCreateProfile = viewModel::createSigningProfile,
                onDeleteProfile = viewModel::deleteSigningProfile,
              )
            }
            composable(ROUTE_HISTORY) {
              HistoryScreen(
                items = uiState.historyItems,
                onSaveItem = { item ->
                  launchSave(
                    item.outputFilePath,
                    item.outputFileName,
                    item.kind != ArchiveKind.GRADLE_SOURCE,
                  )
                },
                onShareItem = { item ->
                  launchShare(
                    item.outputFilePath,
                    item.outputFileName,
                    item.kind != ArchiveKind.GRADLE_SOURCE,
                  )
                },
                onClearHistory = viewModel::clearHistory,
              )
            }
          }
        }
      }
    }
  }
}
