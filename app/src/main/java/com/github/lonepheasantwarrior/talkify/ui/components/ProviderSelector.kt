package com.github.lonepheasantwarrior.talkify.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.lonepheasantwarrior.talkify.R
import com.github.lonepheasantwarrior.talkify.domain.model.TtsProvider
import com.github.lonepheasantwarrior.talkify.infrastructure.app.telemetry.AppPageTracker
import com.github.lonepheasantwarrior.talkify.ui.theme.LocalWindowLayout

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderSelector(
    currentProvider: TtsProvider,
    availableProviders: List<TtsProvider>,
    onOpen: () -> Unit,
    onProviderSelected: (TtsProvider) -> Unit,
    modifier: Modifier = Modifier
) {
    var showBottomSheet by remember { mutableStateOf(false) }
    // 跳过"半展开"中间锚点（Hidden -> Expanded），避免内容高于一屏时
    // 抽屉在中间/顶部锚点间来回切换引起的抖动（与 ConfigBottomSheet 保持一致）
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    Card(
        onClick = {
            AppPageTracker.surfaceOpened(
                AppPageTracker.SURFACE_PROVIDER_SELECT,
                AppPageTracker.SOURCE_MAIN
            )
            onOpen()
            showBottomSheet = true
        },
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.shapes.medium
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.current_provider),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = currentProvider.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = currentProvider.subtitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showBottomSheet) {
        val colors = MaterialTheme.colorScheme
        ModalBottomSheet(
            onDismissRequest = { showBottomSheet = false },
            sheetState = sheetState,
            sheetMaxWidth = LocalWindowLayout.current.contentMaxWidth,
        ) {
            val initial = availableProviders.indexOfFirst { it.id == currentProvider.id }.coerceAtLeast(0)
            LazyColumn(
                state = rememberLazyListState(initialFirstVisibleItemIndex = initial),
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(availableProviders, key = { _, provider -> provider.id }) { index, provider ->
                    val selected = provider.id == currentProvider.id
                    val leadingContainer = if (selected) colors.primary else colors.secondaryContainer
                    val leadingContent = if (selected) colors.onPrimary else colors.onSecondaryContainer
                    SegmentedListItem(
                        selected = selected,
                        onClick = {
                            showBottomSheet = false
                            onProviderSelected(provider)
                        },
                        shapes = ListItemDefaults.segmentedShapes(index, availableProviders.size),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = colors.surfaceContainerLowest,
                            selectedContainerColor = colors.primaryContainer,
                            selectedContentColor = colors.onPrimaryContainer,
                            selectedSupportingContentColor = colors.onPrimaryContainer,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        leadingContent = {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .background(leadingContainer, MaterialTheme.shapes.medium),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = leadingContent,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        },
                        supportingContent = {
                            Text(
                                provider.subtitle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            )
                        },
                        trailingContent = if (!selected) null else ({
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = stringResource(R.string.immersive_current_tag),
                                tint = colors.onPrimaryContainer,
                            )
                        }),
                    ) {
                        Text(provider.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
