package com.afternet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.afternet.R
import com.afternet.storage.ReportRow
import com.afternet.ui.components.EmptyStatePanel
import com.afternet.ui.theme.AfternetPalette
import com.afternet.ui.theme.AfternetTheme

enum class OriginFilter { ALL, MINE, FROM_PEERS }
enum class StatusFilter { ALL, PENDING, STORED_BY_PEERS, GATEWAY_OR_CONFIRMED, INACTIVE }

@Composable
fun ReportsScreen(
    rows: List<ReportRow>,
    nowMs: Long,
    onOpenReport: (String) -> Unit,
    onCreateSos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AfternetTheme.colors
    var originFilter by rememberSaveable { mutableStateOf(OriginFilter.ALL) }
    var statusFilter by rememberSaveable { mutableStateOf(StatusFilter.ALL) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val filtered = remember(rows, originFilter, statusFilter, searchQuery, nowMs) {
        val q = searchQuery.trim().lowercase()
        rows.filter { row ->
            val originOk = when (originFilter) {
                OriginFilter.ALL -> true
                OriginFilter.MINE -> row.isLocalOrigin
                OriginFilter.FROM_PEERS -> !row.isLocalOrigin
            }
            if (!originOk) return@filter false
            if (q.isNotEmpty()) {
                val matches = row.content.lowercase().contains(q) ||
                    row.category.lowercase().contains(q) ||
                    categoryLabel(row.category).lowercase().contains(q) ||
                    row.messageId.lowercase().contains(q) ||
                    row.responderAckBy.orEmpty().lowercase().contains(q)
                if (!matches) return@filter false
            }
            val summary = classifyReportStatus(row, nowMs)
            when (statusFilter) {
                StatusFilter.ALL -> true
                StatusFilter.PENDING -> summary.isPendingTransfer
                StatusFilter.STORED_BY_PEERS -> summary.isStoredByPeer && !summary.isInactive
                StatusFilter.GATEWAY_OR_CONFIRMED ->
                    !summary.isInactive && (
                        row.deliveryState == "RECEIVED_BY_GATEWAY" ||
                            row.deliveryState == "ACKNOWLEDGED_BY_RESPONDER"
                        )
                StatusFilter.INACTIVE -> summary.isInactive
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surfaceCanvas),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.reports_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.textPrimary,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = stringResource(R.string.reports_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                    Button(
                        onClick = onCreateSos,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AfternetPalette.EmergencyRed,
                            contentColor = Color.White,
                        ),
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Text("SOS", modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }

            item(key = "search_bar") {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search description, category, or ID…") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            item(key = "origin_filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = originFilter == OriginFilter.ALL,
                        onClick = { originFilter = OriginFilter.ALL },
                        label = { Text("${stringResource(R.string.reports_filter_all)} (${rows.size})") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    FilterChip(
                        selected = originFilter == OriginFilter.MINE,
                        onClick = { originFilter = OriginFilter.MINE },
                        label = {
                            Text("${stringResource(R.string.reports_filter_mine)} (${rows.count { it.isLocalOrigin }})")
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    FilterChip(
                        selected = originFilter == OriginFilter.FROM_PEERS,
                        onClick = { originFilter = OriginFilter.FROM_PEERS },
                        label = {
                            Text("${stringResource(R.string.reports_filter_peers)} (${rows.count { !it.isLocalOrigin }})")
                        },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                }
            }

            item(key = "status_filters") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = statusFilter == StatusFilter.ALL,
                        onClick = { statusFilter = StatusFilter.ALL },
                        label = { Text(stringResource(R.string.reports_status_all)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    FilterChip(
                        selected = statusFilter == StatusFilter.PENDING,
                        onClick = { statusFilter = StatusFilter.PENDING },
                        label = { Text(stringResource(R.string.reports_status_pending)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    FilterChip(
                        selected = statusFilter == StatusFilter.STORED_BY_PEERS,
                        onClick = { statusFilter = StatusFilter.STORED_BY_PEERS },
                        label = { Text(stringResource(R.string.reports_status_stored)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    FilterChip(
                        selected = statusFilter == StatusFilter.GATEWAY_OR_CONFIRMED,
                        onClick = { statusFilter = StatusFilter.GATEWAY_OR_CONFIRMED },
                        label = { Text("Gateway / Confirmed") },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                    FilterChip(
                        selected = statusFilter == StatusFilter.INACTIVE,
                        onClick = { statusFilter = StatusFilter.INACTIVE },
                        label = { Text(stringResource(R.string.reports_status_inactive)) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    )
                }
            }

            if (filtered.isEmpty()) {
                item(key = "empty") {
                    EmptyStatePanel(
                        title = if (rows.isEmpty()) {
                            stringResource(R.string.home_empty_title)
                        } else {
                            "No reports match these filters"
                        },
                        body = if (rows.isEmpty()) {
                            stringResource(R.string.home_empty_body)
                        } else {
                            "Change or reset the origin and status filters above to see all stored reports."
                        },
                        icon = Icons.Outlined.Description,
                        action = if (rows.isEmpty()) {
                            {
                                Button(
                                    onClick = onCreateSos,
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AfternetPalette.EmergencyRed,
                                        contentColor = Color.White,
                                    ),
                                ) {
                                    Text(stringResource(R.string.home_sos_cta_title))
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            } else {
                items(filtered, key = { it.messageId }) { row ->
                    ReportSummaryCard(
                        row = row,
                        nowMs = nowMs,
                        onClick = { onOpenReport(row.messageId) },
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
