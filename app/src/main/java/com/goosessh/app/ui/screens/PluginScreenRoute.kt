package com.goosessh.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.goosessh.app.plugins.RegisteredPluginScreen
import com.goosessh.app.ui.components.GooseTopBar

@Composable
fun PluginScreenRoute(
    registered: RegisteredPluginScreen,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = { GooseTopBar(title = registered.screen.title, onBack = onBack) },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            registered.screen.content()
        }
    }
}
