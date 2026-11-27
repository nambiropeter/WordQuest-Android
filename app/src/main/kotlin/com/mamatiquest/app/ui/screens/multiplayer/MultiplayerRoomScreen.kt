package com.mamatiquest.app.ui.screens.multiplayer

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mamatiquest.app.data.ContentStore
import com.mamatiquest.app.models.GameTheme
import com.mamatiquest.app.models.PartyMode
import com.mamatiquest.app.models.PartyTeams
import com.mamatiquest.app.models.toColorInt
import com.mamatiquest.app.services.LocalMultiplayerService
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import com.mamatiquest.app.ui.theme.MultiplayerGradient
import com.mamatiquest.app.ui.theme.brush
import com.mamatiquest.app.ui.theme.sfSymbolToIcon
import com.mamatiquest.app.viewmodels.MultiplayerViewModel

/** Android counterpart to iOS's `MultiplayerRoomView` — host controls (theme/question count/start) or a waiting state for guests, plus the shared player list. */
@Composable
fun MultiplayerRoomScreen(vm: MultiplayerViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val contentStore = androidx.compose.runtime.remember { ContentStore.getInstance(context) }
    val questionCountOptions = listOf(5, 8, 12)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (vm.isHost) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("MODE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        PartyMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = vm.mode == mode,
                                onClick = { vm.setPartyMode(mode) },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = PartyMode.entries.size),
                                icon = {},
                            ) { Text(mode.pickerTitle, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                    Text(vm.mode.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (vm.mode.isWordSearch) "WORD THEMES" else "THEMES", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        if (vm.selectedThemeIds.size > 1) "Multi-theme: ${vm.selectedThemeIds.size} picked" else "Tap several to mix themes",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ThemeChip(selected = vm.isThemeSelected(null), label = "Mixed", icon = null, gradient = MultiplayerGradient) {
                        vm.toggleTheme(null)
                    }
                    contentStore.themes.forEach { theme ->
                        ThemeChip(
                            selected = vm.isThemeSelected(theme.id),
                            label = theme.name,
                            icon = theme.icon,
                            gradient = theme.brush(),
                        ) { vm.toggleTheme(theme.id) }
                    }
                }

                if (vm.mode == PartyMode.CLASSIC) Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("QUESTIONS", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        questionCountOptions.forEachIndexed { index, count ->
                            SegmentedButton(
                                selected = vm.questionCount == count,
                                onClick = { vm.questionCount = count },
                                shape = SegmentedButtonDefaults.itemShape(index = index, count = questionCountOptions.size),
                            ) { Text("$count") }
                        }
                    }
                }

                if (vm.mode == PartyMode.DUEL) {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Category Draft", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Players take turns picking each round's theme", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = vm.draft, onCheckedChange = { vm.setDraftEnabled(it) })
                    }
                }

                vm.startProblem?.let { problem ->
                    Text(
                        problem,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF9800),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    )
                }
                Button(
                    onClick = { vm.startGame() },
                    enabled = vm.startProblem == null,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Text(" Start Game", fontWeight = FontWeight.Bold)
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    "Waiting for the host to start the game…",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val themeSummary = when (vm.selectedThemeIds.size) {
                    0 -> "Mixed"
                    1 -> vm.theme(vm.selectedThemeIds[0]).name
                    else -> "${vm.selectedThemeIds.size} themes"
                }
                Text("${vm.mode.title} · $themeSummary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    vm.mode.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
        }

        if (vm.mode.isTeamMode) TeamLists(vm) else PlayerList(vm)

        val limit = if (vm.mode == PartyMode.DUEL) 2 else LocalMultiplayerService.MAX_PEERS
        if (vm.isHost && vm.mode != PartyMode.CLASSIC && vm.partyPlayers.size < limit) {
            Surface(
                onClick = { vm.addBot() },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Memory, contentDescription = null)
                    Text("  Add a Bot", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun PlayerRow(vm: MultiplayerViewModel, id: String, name: String, bot: Boolean, tint: Color, swapTo: Int? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(if (bot) Icons.Filled.Memory else Icons.Filled.Person, contentDescription = null, tint = tint)
        Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        when {
            id == vm.myId -> Text("(You)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            bot -> Text("(Bot)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            vm.isHost && vm.mode != PartyMode.CLASSIC && (vm.versionOf(id) ?: 1) < vm.mode.minVersion ->
                Text("needs update", style = MaterialTheme.typography.bodySmall, color = Color(0xFFFF9800))
        }
        Spacer(modifier = Modifier.weight(1f))
        if (swapTo != null) {
            IconButton(onClick = { vm.moveToTeam(id, swapTo) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.SwapHoriz, contentDescription = "Move to other team", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (bot && vm.isHost) {
            IconButton(onClick = { vm.removeBot(id) }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Cancel, contentDescription = "Remove bot", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun TeamLists(vm: MultiplayerViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        for (team in 0..1) {
            val members = vm.partyPlayers.filter { it.teamIndex == team }
            val color = Color(PartyTeams.colors[team].toColorInt())
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(10.dp).background(color, CircleShape))
                    Text(
                        "  ${PartyTeams.names[team].uppercase()} (${members.size})",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (vm.myTeam != team) {
                        TextButton(onClick = { vm.setMyTeam(team) }) { Text("Join", fontWeight = FontWeight.Bold) }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                ) {
                    Column {
                        if (members.isEmpty()) {
                            Text("No one yet", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                        }
                        members.forEachIndexed { index, p ->
                            PlayerRow(vm, p.id, p.name, p.isBot, color, swapTo = if (vm.isHost) 1 - team else null)
                            if (index < members.size - 1) HorizontalDivider(modifier = Modifier.padding(start = 44.dp))
                        }
                    }
                }
            }
        }
        if (vm.isHost) {
            Text(
                "Tap the arrows to move players between teams.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun ThemeChip(selected: Boolean, label: String, icon: String?, gradient: androidx.compose.ui.graphics.Brush, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.size(width = 68.dp, height = 64.dp).let {
            if (selected) it.background(gradient, RoundedCornerShape(14.dp)) else it
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                icon?.let { sfSymbolToIcon(it) } ?: Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PlayerList(vm: MultiplayerViewModel) {
    // Classic lists every human; Duel lists the party roster (which may include a bot).
    val listed = if (vm.mode == PartyMode.CLASSIC || vm.partyPlayers.isEmpty()) {
        vm.players.map { Triple(it.id, it.name, false) }
    } else {
        vm.partyPlayers.map { Triple(it.id, it.name, it.isBot) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "PLAYERS (${listed.size}/${if (vm.mode == PartyMode.DUEL) 2 else LocalMultiplayerService.MAX_PEERS})",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )

        if (vm.isHost && vm.players.size >= com.mamatiquest.app.services.LocalMultiplayerService.MAX_PEERS) {
            Text(
                "Session is full — this game supports up to ${com.mamatiquest.app.services.LocalMultiplayerService.MAX_PEERS} players.",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFF9800),
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Column {
                listed.forEachIndexed { index, player ->
                    PlayerRow(vm, player.first, player.second, player.third,
                        if (vm.mode == PartyMode.RACE) Color(vm.claimColorHex(player.first).toColorInt()) else MaterialTheme.colorScheme.primary)
                    if (index < listed.size - 1) {
                        androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(start = 44.dp))
                    }
                }
            }
        }
    }
}
