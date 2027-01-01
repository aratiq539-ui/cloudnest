package com.example.cloudnest.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.cloudnest.MainViewModel
import com.example.cloudnest.R

@Composable
fun AppRoot(vm: MainViewModel = viewModel(), onRequestUnlock: () -> Unit = {}) {
    val configured by vm.configured.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val locked by vm.locked.collectAsStateWithLifecycle()
    val stage = when {
        !prefs.onboardingDone -> 0
        !configured -> 1
        !prefs.permissionsDone -> 2
        else -> 3
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().aurora(MaterialTheme.colorScheme.primary, LocalAccentSecond.current)) {
            AnimatedContent(
                targetState = stage,
                transitionSpec = {
                    (fadeIn(tween(350)) + slideInHorizontally(tween(350)) { it / 8 }) togetherWith fadeOut(tween(200))
                },
                label = "stage",
            ) { s ->
                when (s) {
                    0 -> OnboardingScreen(vm)
                    1 -> SetupScreen(vm)
                    2 -> PermissionsScreen(vm, wizard = true, onClose = { vm.finishPermissions() })
                    else -> MainScaffold(vm)
                }
            }
            ViewerOverlay(vm)
            AnimatedVisibility(visible = locked, enter = fadeIn(tween(150)), exit = fadeOut(tween(250))) {
                LockScreen(onUnlock = onRequestUnlock)
            }
        }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF0F766E), Color(0xFF14B8A6)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
            }
            Text(
                stringResource(R.string.lock_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 24.dp),
            )
            Text(
                stringResource(R.string.lock_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            Button(onClick = onUnlock, modifier = Modifier.padding(top = 24.dp)) {
                Text(stringResource(R.string.btn_unlock))
            }
        }
    }
}

@Composable
private fun MainScaffold(vm: MainViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var showHealth by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collect { snackbar.showSnackbar(it) }
    }
    val navItems = remember {
        listOf(
            NavItem(Icons.Outlined.Home, Icons.Filled.Home, R.string.tab_home),
            NavItem(Icons.Outlined.PhotoLibrary, Icons.Filled.PhotoLibrary, R.string.tab_library),
            NavItem(Icons.Outlined.Folder, Icons.Filled.Folder, R.string.tab_files),
            NavItem(Icons.Outlined.Settings, Icons.Filled.Settings, R.string.tab_settings),
        )
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = { AppBottomBar(navItems, tab) { tab = it } },
        ) { padding ->
            AnimatedContent(
                targetState = tab,
                modifier = Modifier.padding(padding),
                transitionSpec = {
                    (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 24 }) togetherWith fadeOut(tween(120))
                },
                label = "tab",
            ) { t ->
                when (t) {
                    0 -> HomeScreen(
                        vm,
                        onOpenHealth = { showHealth = true },
                        onOpenSettings = { tab = 3 },
                        onOpenCategory = {
                            vm.selectCategory(it)
                            tab = 1
                        },
                    )

                    1 -> LibraryScreen(vm)
                    2 -> CloudScreen(vm)
                    else -> SettingsScreen(vm, onOpenHealth = { showHealth = true })
                }
            }
        }

        AnimatedVisibility(
            visible = showHealth,
            enter = slideInVertically(tween(300)) { it } + fadeIn(tween(300)),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(250)),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                PermissionsScreen(vm, wizard = false, onClose = { showHealth = false })
            }
        }
    }
    BackHandler(enabled = showHealth) { showHealth = false }
}
