package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.SubscriptionMetadataParser
import com.example.data.db.CustomServerEntity
import com.example.data.db.SubscriptionEntity
import com.example.ui.components.formatTimeShort

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionsManagerSheet(
    subscriptions: List<SubscriptionEntity>,
    servers: List<CustomServerEntity>,
    isUpdating: Boolean,
    isBusyScanning: Boolean,
    autoUpdateEnabled: Boolean = false,
    autoUpdateIntervalHours: Int = 12,
    onUpdateAutoUpdate: (Boolean, Int) -> Unit = { _, _ -> },
    onInspectSubscription: (SubscriptionEntity) -> Unit = {},
    onRefreshOne: (SubscriptionEntity) -> Unit,
    onUpdate: (SubscriptionEntity, String, String?) -> Unit,
    onDelete: (SubscriptionEntity) -> Unit,
    onClose: () -> Unit
) {
    val countBySub = remember(servers) {
        servers.groupingBy { it.subscriptionId }.eachCount()
    }
    var editingSub by remember { mutableStateOf<SubscriptionEntity?>(null) }
    var deletingSub by remember { mutableStateOf<SubscriptionEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Управление подписками",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Подписок: ${subscriptions.size} • Всего узлов: ${servers.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = onClose,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Готово")
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("subs_auto_update_card"),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(
                width = 1.dp,
                color = if (autoUpdateEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Автообновление подписок",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (autoUpdateEnabled) {
                                "Каждые $autoUpdateIntervalHours ч (при открытии и в фоне)"
                            } else {
                                "Обновление только вручную"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoUpdateEnabled,
                        onCheckedChange = { onUpdateAutoUpdate(it, autoUpdateIntervalHours) },
                        modifier = Modifier.testTag("subs_auto_update_toggle")
                    )
                }
                if (autoUpdateEnabled) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(6, 12, 24, 48).forEach { hrs ->
                            FilterChip(
                                selected = autoUpdateIntervalHours == hrs,
                                onClick = { onUpdateAutoUpdate(true, hrs) },
                                label = { Text("${hrs}ч") },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("subs_auto_update_interval_${hrs}h")
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (subscriptions.isEmpty()) {
            Text(
                text = "Подписок пока нет. Импортируйте URL, файл или Custom JSON.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                items(subscriptions, key = { it.id }) { sub ->
                    val hasUrl = !sub.url.isNullOrBlank()
                    val count = countBySub[sub.id] ?: 0
                    Surface(
                        onClick = { onInspectSubscription(sub) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sub_row_${sub.id}"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (hasUrl) Icons.Outlined.Link else Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (hasUrl) sub.url.orEmpty() else "Локальный импорт",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$count серв. • ${formatTimeShort(sub.lastUpdatedMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                                val metaLine = buildString {
                                    SubscriptionMetadataParser.formatTrafficLabel(
                                        sub.uploadBytes,
                                        sub.downloadBytes,
                                        sub.totalBytes
                                    )?.let { append(it) }
                                    sub.expireAtSec?.takeIf { it > 0L }?.let { exp ->
                                        if (isNotEmpty()) append(" • ")
                                        val isExp = exp <= System.currentTimeMillis() / 1000L
                                        val date = SubscriptionMetadataParser.formatExpiryDateRu(exp)
                                        append(if (isExp) "Истекла: $date" else "до $date")
                                    }
                                }
                                if (metaLine.isNotEmpty()) {
                                    Text(
                                        text = metaLine,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onInspectSubscription(sub) },
                                modifier = Modifier.testTag("info_sub_button_${sub.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = "Настройки подписки ${sub.name}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (hasUrl) {
                                IconButton(
                                    onClick = { onRefreshOne(sub) },
                                    enabled = !isUpdating && !isBusyScanning,
                                    modifier = Modifier.testTag("refresh_sub_button_${sub.id}")
                                ) {
                                    if (isUpdating) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Outlined.Refresh,
                                            contentDescription = "Обновить подписку ${sub.name}",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { editingSub = sub },
                                modifier = Modifier.testTag("edit_sub_button_${sub.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = "Изменить подписку ${sub.name}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { deletingSub = sub },
                                modifier = Modifier.testTag("delete_sub_button_${sub.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Удалить подписку ${sub.name}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingSub?.let { sub ->
        var name by remember(sub.id) { mutableStateOf(sub.name) }
        var url by remember(sub.id) { mutableStateOf(sub.url.orEmpty()) }
        val urlTrim = url.trim()
        val urlValid = urlTrim.isEmpty() ||
            urlTrim.startsWith("http://", ignoreCase = true) ||
            urlTrim.startsWith("https://", ignoreCase = true)
        val canSave = name.trim().isNotEmpty() && urlValid

        AlertDialog(
            onDismissRequest = { editingSub = null },
            title = { Text("Изменить подписку") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Название") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_sub_name_input")
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("URL подписки (необязательно)") },
                        placeholder = { Text("https://...") },
                        singleLine = true,
                        isError = !urlValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_sub_url_input")
                    )
                    if (!urlValid) {
                        Text(
                            text = "URL должен начинаться с http:// или https://",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onUpdate(sub, name, urlTrim.ifEmpty { null })
                        editingSub = null
                    },
                    enabled = canSave,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("save_sub_edit_button")
                ) {
                    Text("Сохранить")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { editingSub = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Отмена")
                }
            }
        )
    }

    deletingSub?.let { sub ->
        val count = countBySub[sub.id] ?: 0
        AlertDialog(
            onDismissRequest = { deletingSub = null },
            title = { Text("Удалить подписку?") },
            text = {
                Text("Подписка «${sub.name}» и все её серверы ($count шт.) будут удалены.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(sub)
                        deletingSub = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("confirm_delete_sub_button")
                ) {
                    Text("Удалить")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { deletingSub = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Отмена")
                }
            }
        )
    }
}
