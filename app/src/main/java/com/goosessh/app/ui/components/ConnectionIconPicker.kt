package com.goosessh.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConnectionIconPickerDialog(
    iconKind: String,
    iconValue: String,
    iconColorArgb: Long?,
    onChange: (kind: String, value: String, colorArgb: Long?) -> Unit,
    onPickImage: () -> Unit,
    onDismiss: () -> Unit,
) {
    var emoji by remember(iconKind, iconValue) {
        mutableStateOf(if (iconKind == "emoji") iconValue else "")
    }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 4.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Connection icon",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close icon picker")
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ConnectionIconBadge(
                        iconKind = iconKind,
                        iconValue = iconValue,
                        iconColorArgb = iconColorArgb,
                        size = 52.dp,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Preview", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Built-in or SVG icons can be tinted below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (iconKind != "default") {
                        TextButton(
                            onClick = {
                                emoji = ""
                                onChange("default", "", null)
                            },
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text("Reset")
                        }
                    }
                }

                Text("Built-in icons", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ConnectionIconCatalog.builtIns.forEach { option ->
                        val selected = iconKind == "builtin" && iconValue == option.id
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .border(
                                    width = if (selected) 2.dp else 0.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable {
                                    onChange("builtin", option.id, iconColorArgb)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = option.label,
                                tint = iconColorArgb?.let { Color(it.toInt()) }
                                    ?: if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }

                if (iconKind == "builtin" || iconKind == "svg") {
                    Text("Icon colour", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ConnectionIconCatalog.colorChoices.forEach { argb ->
                            val selected = iconColorArgb == argb
                            val swatch = if (argb == null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color(argb.toInt())
                            }
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .background(
                                        color = if (argb == null) {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        } else {
                                            swatch
                                        },
                                        shape = CircleShape,
                                    )
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    )
                                    .clickable { onChange(iconKind, iconValue, argb) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (argb == null) {
                                    Text("A", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                Text("Emoji", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppOutlinedTextField(
                        value = emoji,
                        onValueChange = { value ->
                            emoji = value
                            if (value.isNotBlank()) {
                                onChange("emoji", value.trim().take(16), null)
                            }
                        },
                        label = { Text("Emoji") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            if (emoji.isNotBlank()) onChange("emoji", emoji.trim().take(16), null)
                        },
                        enabled = emoji.isNotBlank(),
                    ) {
                        Text("Use")
                    }
                }

                Text("Uploaded image or SVG", style = MaterialTheme.typography.titleSmall)
                OutlinedButton(
                    onClick = onPickImage,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(if (iconKind == "image" || iconKind == "svg") "Replace image" else "Choose image or SVG")
                }
                Text(
                    "PNG, JPEG, WebP or a single-colour SVG (resized to 128px).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
