package com.example.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.SubscriptionMetadataParser
import com.example.data.db.SubscriptionEntity

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubscriptionInfoCard(
    subscription: SubscriptionEntity,
    totalSubscriptionsCount: Int,
    hasUrlSubscriptions: Boolean,
    isUpdating: Boolean,
    refreshEnabled: Boolean,
    onManageClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onOpenUrl: ((String) -> Unit)? = null,
    autoUpdateEnabled: Boolean = false,
    autoUpdateIntervalHours: Int = 12,
    onDetailsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val openExternal: (String) -> Unit = onOpenUrl ?: { raw ->
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    val hasMetadata = subscription.hasMetadata
    var expanded by rememberSaveable(subscription.id) { mutableStateOf(true) }

    val trafficLabel = SubscriptionMetadataParser.formatTrafficLabel(
        uploadBytes = subscription.uploadBytes,
        downloadBytes = subscription.downloadBytes,
        totalBytes = subscription.totalBytes
    )
    val usedBytes = (subscription.uploadBytes ?: 0L) + (subscription.downloadBytes ?: 0L)
    val isUnlimited = subscription.totalBytes == null || subscription.totalBytes <= 0L
    val progress = if (!isUnlimited) {
        (usedBytes.toDouble() / subscription.totalBytes!!.toDouble()).toFloat().coerceIn(0f, 1f)
    } else {
        1f
    }

    val nowSec = System.currentTimeMillis() / 1000L
    val expireSec = subscription.expireAtSec?.takeIf { it > 0L }
    val isExpired = expireSec != null && expireSec <= nowSec
    val expiryText = expireSec?.let {
        val formatted = SubscriptionMetadataParser.formatExpiryDateRu(it)
        if (isExpired) "Истекла: $formatted" else "Активна до: $formatted"
    }

    val primaryActionUrl = subscription.announceUrl ?: subscription.webPageUrl ?: subscription.supportUrl
    val titleText = if (totalSubscriptionsCount > 1 && !hasMetadata) {
        "Подписки: $totalSubscriptionsCount"
    } else {
        subscription.name
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("subscription_info_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!hasMetadata) {
                    Icon(
                        imageVector = if (hasUrlSubscriptions) Icons.Outlined.Link else Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("subscription_card_title")
                    )
                    val subtitle = buildString {
                        if (totalSubscriptionsCount > 1) {
                            append("Подписок: $totalSubscriptionsCount • ")
                        }
                        if (subscription.lastUpdatedMs > 0L) {
                            append("Обновлено: ${formatTimeShort(subscription.lastUpdatedMs)}")
                        }
                        if (autoUpdateEnabled) {
                            if (isNotEmpty()) append(" • ")
                            append("автообн. ${autoUpdateIntervalHours}ч")
                        } else {
                            subscription.updateIntervalHours?.let { hrs ->
                                if (isNotEmpty()) append(" • ")
                                append("авто ${hrs}ч")
                            }
                        }
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (onDetailsClick != null) {
                    IconButton(
                        onClick = onDetailsClick,
                        modifier = Modifier.testTag("sub_card_details_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Настройки подписки",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(
                    onClick = onManageClick,
                    modifier = Modifier.testTag("manage_subscriptions_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = "Управление подписками",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (hasUrlSubscriptions) {
                    IconButton(
                        onClick = onRefreshClick,
                        enabled = refreshEnabled && !isUpdating,
                        modifier = Modifier.testTag("refresh_subscriptions_button")
                    ) {
                        if (isUpdating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Обновить подписку",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (hasMetadata) {
                    IconButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.testTag("toggle_sub_info_button")
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (expanded) "Свернуть информацию" else "Развернуть информацию",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Expandable metadata content
            AnimatedVisibility(visible = hasMetadata && expanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    if (trafficLabel != null || expiryText != null) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            itemVerticalAlignment = Alignment.CenterVertically
                        ) {
                            if (trafficLabel != null) {
                                val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                val fillColor = if (!isUnlimited && progress >= 0.95f) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                                Box(
                                    modifier = Modifier
                                        .widthIn(min = 124.dp, max = 180.dp)
                                        .height(28.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(trackColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .fillMaxWidth(progress)
                                            .fillMaxHeight()
                                            .background(fillColor)
                                    )
                                    Text(
                                        text = trafficLabel,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isUnlimited || progress >= 0.45f) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        modifier = Modifier
                                            .padding(horizontal = 12.dp)
                                            .testTag("subscription_traffic_label")
                                    )
                                }
                            }
                            if (expiryText != null) {
                                Text(
                                    text = expiryText,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (isExpired) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    color = if (isExpired) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.testTag("subscription_expiry_label")
                                )
                            }
                        }
                    }

                    val announceText = subscription.announce?.takeIf { it.isNotBlank() }
                    val hasSecondaryLinks = (!subscription.webPageUrl.isNullOrBlank() && subscription.webPageUrl != primaryActionUrl) ||
                        (!subscription.supportUrl.isNullOrBlank() && subscription.supportUrl != primaryActionUrl)

                    if (announceText != null || primaryActionUrl != null) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = if (hasSecondaryLinks) 2.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                if (announceText != null) {
                                    Text(
                                        text = announceText,
                                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("subscription_announce_text")
                                    )
                                } else {
                                    Text(
                                        text = "Открыть страницу подписки",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (primaryActionUrl != null) {
                                IconButton(
                                    onClick = { openExternal(primaryActionUrl) },
                                    modifier = Modifier.testTag("open_sub_announce_url_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = "Открыть ссылку подписки",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    if (hasSecondaryLinks) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val webUrl = subscription.webPageUrl?.takeIf { it != primaryActionUrl }
                            if (webUrl != null) {
                                TextButton(
                                    onClick = { openExternal(webUrl) },
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("open_sub_web_url_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Сайт / продлить", maxLines = 1)
                                }
                            }
                            val supportUrl = subscription.supportUrl?.takeIf { it != primaryActionUrl }
                            if (supportUrl != null) {
                                TextButton(
                                    onClick = { openExternal(supportUrl) },
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("open_sub_support_url_button")
                                ) {
                                    Icon(Icons.Outlined.SupportAgent, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Поддержка", maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
