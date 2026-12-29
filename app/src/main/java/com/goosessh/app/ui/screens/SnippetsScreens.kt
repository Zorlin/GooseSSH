package com.goosessh.app.ui.screens

import com.goosessh.app.ui.components.AppOutlinedTextField

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.goosessh.app.data.AppRepository
import com.goosessh.app.data.Snippet
import com.goosessh.app.ui.components.ConfirmDialog
import com.goosessh.app.ui.components.EmptyState
import com.goosessh.app.ui.components.GooseTopBar
import com.goosessh.app.ui.components.SnippetCard

@Composable
fun SnippetsScreen(
    repository: AppRepository,
    onBack: () -> Unit,
    onEditSnippet: (String?) -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    var deleteId by remember { mutableStateOf<String?>(null) }
    val sortedSnippets = remember(state.snippets) {
        state.snippets.sortedBy { it.displayName().lowercase() }
    }

    Scaffold(
        topBar = {
            GooseTopBar(
                title = "Snippets",
                onBack = onBack,
                actions = {
                    IconButton(onClick = { onEditSnippet(null) }) {
                        Icon(Icons.Default.Add, contentDescription = "New snippet")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { onEditSnippet(null) }) {
                Icon(Icons.Default.Add, contentDescription = "New snippet")
            }
        },
    ) { padding ->
        if (state.snippets.isEmpty()) {
            EmptyState(
                icon = Icons.Default.Code,
                title = "No snippets yet",
                message = "Save commands you run often and inject them into a session, or run them automatically on connect.",
                actionLabel = "New snippet",
                onAction = { onEditSnippet(null) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(sortedSnippets, key = { it.id }) { snippet ->
                    SnippetCard(
                        snippet = snippet,
                        onEdit = { onEditSnippet(snippet.id) },
                        onDelete = { deleteId = snippet.id },
                    )
                }
            }
        }
    }

    val pending = deleteId
    if (pending != null) {
        val snippet = state.snippets.firstOrNull { it.id == pending }
        ConfirmDialog(
            title = "Delete snippet?",
            message = "Delete ${snippet?.displayName() ?: "this snippet"}? Connections set to run it on connect will be updated.",
            onConfirm = { repository.deleteSnippet(pending) },
            onDismiss = { deleteId = null },
        )
    }
}

@Composable
fun SnippetEditorScreen(
    repository: AppRepository,
    snippetId: String?,
    onBack: () -> Unit,
) {
    val existing = remember(snippetId) {
        repository.state.value.snippets.firstOrNull { it.id == snippetId }
    }
    var nickname by remember(snippetId) { mutableStateOf(existing?.nickname.orEmpty()) }
    var content by remember(snippetId) { mutableStateOf(existing?.content.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        val cleanContent = content.trimEnd()
        if (cleanContent.isBlank()) {
            error = "Snippet content cannot be empty"
            return
        }
        error = null
        repository.saveSnippet(
            (existing ?: Snippet()).copy(
                nickname = nickname.trim(),
                content = cleanContent,
            ),
        )
        onBack()
    }

    Scaffold(
        topBar = {
            GooseTopBar(
                title = if (existing == null) "New snippet" else "Edit snippet",
                onBack = onBack,
                actions = {
                    TextButton(onClick = { save() }) { Text("Save") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppOutlinedTextField(
                value = nickname,
                onValueChange = { nickname = it },
                label = { Text("Nickname (optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            AppOutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("Command / script") },
                minLines = 8,
                maxLines = 18,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "A trailing newline is added when the snippet is run.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
