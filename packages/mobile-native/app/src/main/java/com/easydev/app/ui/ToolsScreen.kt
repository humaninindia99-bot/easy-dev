package com.easydev.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.CatalogItem
import com.easydev.app.data.Screen

/**
 * Agents & tools catalogue: agents (GET /agent, tap to use), tools, MCP
 * servers, skills and custom commands (GET /command) from the coding
 * server — probed endpoints with a /config fallback, see Api.kt.
 */
@Composable
fun ToolsScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    LaunchedEffect(Unit) { vm.loadCatalog() }

    val tabs = listOf(
        "agents" to Strings.t(lang, "tab_agents"),
        "tools" to Strings.t(lang, "tab_tools"),
        "mcp" to Strings.t(lang, "tab_mcp"),
        "skills" to Strings.t(lang, "tab_skills"),
        "commands" to Strings.t(lang, "tab_commands"),
    )
    val tab = if (tabs.any { it.first == state.toolsTab }) state.toolsTab else "agents"

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(
                Glyph.WRENCH, size = 22.dp,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    Strings.t(lang, "tools_title"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    Strings.t(lang, "tools_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp,
                )
            }
            if (state.catalogLoading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                OutlinedButton(
                    onClick = { vm.loadCatalog() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(Strings.t(lang, "refresh"), fontSize = 12.sp)
                }
            }
        }
        Spacer(Modifier.size(10.dp))

        // Tab pills
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tabs.forEach { (id, label) ->
                val selected = id == tab
                Surface(
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.heightIn(min = 44.dp)
                        .clickable(role = Role.Tab) { vm.openTools(id) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GlyphIcon(
                            when (id) {
                                "agents" -> Glyph.ROBOT
                                "tools" -> Glyph.WRENCH
                                "mcp" -> Glyph.SERVER
                                "skills" -> Glyph.PUZZLE
                                else -> Glyph.TERMINAL
                            },
                            size = 15.dp,
                        )
                        Text(
                            label, fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.size(8.dp))
        state.catalogNote?.let { note ->
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = LocalStatusColors.current.warn,
                lineHeight = 19.sp,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                "agents" -> AgentList(state, vm, lang)
                "tools" -> CatalogList(state.toolItems, lang, state.catalogLoading) {
                    vm.loadCatalog()
                }
                "mcp" -> CatalogList(state.mcpItems, lang, state.catalogLoading) {
                    vm.loadCatalog()
                }
                "skills" -> CatalogList(state.skillItems, lang, state.catalogLoading) {
                    vm.loadCatalog()
                }
                else -> CatalogList(state.commandItems, lang, state.catalogLoading) {
                    vm.loadCatalog()
                }
            }
        }
    }
}

@Composable
private fun AgentList(state: UiState, vm: AppViewModel, lang: String) {
    if (state.agents.isEmpty()) {
        EmptyState(
            Strings.t(lang, "catalog_empty"),
            actionLabel = Strings.t(lang, "refresh"),
            onAction = { vm.loadCatalog() },
        )
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(state.agents, key = { it.name }) { agent ->
            val selected = agent.name == state.settings.agent
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
                    .border(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outlineVariant,
                        MaterialTheme.shapes.medium,
                    ),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            GlyphIcon(
                                Glyph.ROBOT, size = 20.dp,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            LtrIsolate {
                                Text(
                                    agent.name,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                )
                            }
                            StatusChip(
                                Strings.t(
                                    lang,
                                    if (agent.mode == "subagent") "agent_subagent"
                                    else "agent_primary",
                                ),
                            )
                        }
                        if (agent.description.isNotBlank()) {
                            Text(
                                agent.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 19.sp,
                            )
                        }
                    }
                    if (selected) {
                        Icon(
                            Icons.Filled.Check, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(19.dp),
                        )
                    } else if (agent.mode != "subagent") {
                        Button(
                            onClick = {
                                vm.updateSettings { it.copy(agent = agent.name) }
                                vm.go(Screen.CHAT)
                            },
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(Strings.t(lang, "use_agent"), fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CatalogList(
    items: List<CatalogItem>,
    lang: String,
    loading: Boolean,
    onRetry: () -> Unit,
) {
    if (items.isEmpty()) {
        if (loading) {
            LoadingState(Strings.t(lang, "loading"))
        } else {
            EmptyState(
                Strings.t(lang, "catalog_empty"),
                actionLabel = Strings.t(lang, "refresh"),
                onAction = onRetry,
            )
        }
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items, key = { it.kind + ":" + it.name }) { item ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
                    .border(
                        1.dp, MaterialTheme.colorScheme.outlineVariant,
                        MaterialTheme.shapes.medium,
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GlyphIcon(
                            when (item.kind) {
                                "mcp" -> Glyph.SERVER
                                "skill" -> Glyph.PUZZLE
                                "command" -> Glyph.TERMINAL
                                else -> Glyph.WRENCH
                            },
                            size = 17.dp,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        LtrIsolate {
                            Text(
                                if (item.kind == "command") "/${item.name}" else item.name,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    if (item.description.isNotBlank()) {
                        Text(
                            item.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 19.sp,
                        )
                    }
                    if (item.detail.isNotBlank()) {
                        LtrIsolate {
                            Text(
                                item.detail,
                                style = statStyle(11f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
        item { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
    }
}
