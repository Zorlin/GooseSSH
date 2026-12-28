package com.goosessh.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.goosessh.app.GooseApp
import com.goosessh.app.MainActivity
import com.goosessh.app.data.AppState
import com.goosessh.app.data.ConnectionProfile
import com.goosessh.app.shortcuts.LauncherShortcuts

class GooseConnectionsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as GooseApp
        val state = app.repository.state.value
        provideContent {
            GlanceTheme {
                WidgetContent(state)
            }
        }
    }

    @Composable
    private fun WidgetContent(state: AppState) {
        val frequent = state.connections
            .sortedWith(
                compareByDescending<ConnectionProfile> { it.connectionCount > 0 || it.lastConnectedAt > 0 }
                    .thenByDescending { it.lastConnectedAt }
                    .thenBy { it.displayName().lowercase() },
            )
            .take(6)
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(GlanceTheme.colors.surface)
                .padding(12.dp),
        ) {
            Text(
                text = "GooseSSH",
                style = TextStyle(
                    color = GlanceTheme.colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
            Spacer(GlanceModifier.height(6.dp))
            if (frequent.isEmpty()) {
                Text(
                    text = "No saved connections yet",
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
                )
                Spacer(GlanceModifier.height(8.dp))
                Text(
                    text = "Open GooseSSH",
                    style = TextStyle(
                        color = GlanceTheme.colors.primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(GlanceTheme.colors.surfaceVariant)
                        .padding(8.dp)
                        .clickable(
                            actionStartActivity(
                                Intent(LocalContext.current, MainActivity::class.java),
                            ),
                        ),
                )
            } else {
                frequent.forEach { connection ->
                    val launchIntent = Intent(LocalContext.current, MainActivity::class.java).apply {
                        action = LauncherShortcuts.ACTION_OPEN_CONNECTION
                        putExtra(LauncherShortcuts.EXTRA_CONNECTION_ID, connection.id)
                    }
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .background(GlanceTheme.colors.surfaceVariant)
                            .padding(horizontal = 8.dp, vertical = 7.dp)
                            .clickable(actionStartActivity(launchIntent)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val leading = when (connection.iconKind) {
                            "emoji" -> connection.iconValue
                            else -> ">_"
                        }
                        Text(
                            text = leading.ifBlank { ">_" },
                            style = TextStyle(
                                color = GlanceTheme.colors.primary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                        Spacer(GlanceModifier.width(8.dp))
                        Column(modifier = GlanceModifier.fillMaxWidth()) {
                            Text(
                                text = connection.displayName(),
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                maxLines = 1,
                            )
                            Text(
                                text = connection.endpoint(),
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurfaceVariant,
                                    fontSize = 11.sp,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

class GooseWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = GooseConnectionsWidget()
}
