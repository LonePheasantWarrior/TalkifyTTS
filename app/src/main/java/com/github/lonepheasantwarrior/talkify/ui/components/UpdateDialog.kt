package com.github.lonepheasantwarrior.talkify.ui.components

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.UpdateInfo
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppActionTracker
import com.github.lonepheasantwarrior.talkify.service.TtsLogger
import com.github.lonepheasantwarrior.talkify.ui.feedback.FeedbackTone
import com.github.lonepheasantwarrior.talkify.ui.feedback.LocalAppMessenger

/**
 * 更新弹窗
 *
 * @param source 弹窗来源：startup（启动自动检查弹出）/ manual（关于页手动检查弹出）
 */
@Composable
fun UpdateDialog(
    updateInfo: UpdateInfo,
    onDismiss: () -> Unit,
    onRemindLater: () -> Unit,
    modifier: Modifier = Modifier,
    source: String = AppActionTracker.TRIGGER_STARTUP
) {
    val context = LocalContext.current
    val messenger = LocalAppMessenger.current
    val openLinkFailedMessage = stringResource(R.string.open_link_failed)
    val hasReleaseNotes = updateInfo.releaseNotes.isNotEmpty()
    val scrollState = rememberScrollState()

    AlertDialog(
        onDismissRequest = {
            AppActionTracker.updateDialogAction(
                source, AppActionTracker.ACTION_REMIND_LATER, updateInfo.versionName
            )
            onRemindLater()
        },
        modifier = modifier,
        icon = {
            Icon(
                imageVector = Icons.Filled.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.update_available_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
            ) {
                Text(
                    text = stringResource(R.string.update_version_format, updateInfo.versionName),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 8.dp),
                    textAlign = TextAlign.Start
                )

                if (hasReleaseNotes) {
                    Text(
                        text = stringResource(R.string.update_whats_new),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Start
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // 移除固定高度限制，改用滚动容器自适应
                    MarkdownText(
                        content = updateInfo.releaseNotes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                }

                if (updateInfo.downloadUrl != null) {
                    Text(
                        text = stringResource(R.string.update_published_at, updateInfo.publishedAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    AppActionTracker.updateDialogAction(
                        source, AppActionTracker.ACTION_UPDATE_NOW, updateInfo.versionName
                    )
                    if (!openDownloadUrl(context, updateInfo)) {
                        messenger.show(openLinkFailedMessage, FeedbackTone.ERROR)
                    }
                    onDismiss()
                }
            ) {
                Text(
                    text = stringResource(R.string.update_now),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    AppActionTracker.updateDialogAction(
                        source, AppActionTracker.ACTION_REMIND_LATER, updateInfo.versionName
                    )
                    onRemindLater()
                }
            ) {
                Text(
                    text = stringResource(R.string.update_remind_later),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    )
}

private fun openDownloadUrl(context: android.content.Context, updateInfo: UpdateInfo): Boolean {
    return try {
        val downloadUrl = updateInfo.downloadUrl
        val releaseUrl = updateInfo.releaseUrl

        val url = when {
            !downloadUrl.isNullOrEmpty() -> downloadUrl
            !releaseUrl.isNullOrEmpty() -> releaseUrl
            else -> return false
        }

        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        TtsLogger.e("Failed to open download page", e)
        false
    }
}
