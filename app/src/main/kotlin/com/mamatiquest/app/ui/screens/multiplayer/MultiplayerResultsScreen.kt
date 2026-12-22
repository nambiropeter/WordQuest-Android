package com.mamatiquest.app.ui.screens.multiplayer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mamatiquest.app.ui.components.ShareCard
import com.mamatiquest.app.ui.components.rememberShareCardSharer
import com.mamatiquest.app.viewmodels.MultiplayerViewModel
import com.mamatiquest.app.models.PartyMode
import com.mamatiquest.app.models.PartyTeams
import com.mamatiquest.app.models.toColorInt
import androidx.compose.material.icons.filled.Tune

/** Android counterpart to iOS's `MultiplayerResultsView`. */
@Composable
fun MultiplayerResultsScreen(vm: MultiplayerViewModel, onLeave: () -> Unit) {
    val shareCard = rememberShareCardSharer(heroIcon = Icons.Filled.EmojiEvents)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.EmojiEvents, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.height(46.dp))
            Text("Game Over", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
            partyHeadline(vm)?.let { (text, color) ->
                Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = color ?: MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (vm.mode.isTeamMode) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (team in 0..1) {
                        val c = Color(PartyTeams.colors[team].toColorInt())
                        Surface(shape = RoundedCornerShape(14.dp), color = c.copy(alpha = 0.12f), modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(PartyTeams.names[team], style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = c)
                                Text("${vm.teamScore(team)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
            vm.myRank?.let { rank ->
                Text(
                    "You finished #$rank of ${vm.scores.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (vm.myScore != null) {
                TextButton(onClick = {
                    shareCard(ShareCard.Multiplayer(rank = vm.myRank ?: 1, scores = vm.scores, myId = vm.myId))
                }) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.height(16.dp))
                    Text(" Share Result", fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            Column {
                vm.scores.forEachIndexed { index, entry ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RankBadge(index + 1)
                        Text(entry.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        if (entry.id == vm.myId) {
                            Text("(You)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Text("${entry.score}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Black)
                    }
                    if (index < vm.scores.size - 1) HorizontalDivider(modifier = Modifier.padding(start = 56.dp))
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (vm.isHost) {
                val problem = vm.startProblem
                if (problem != null) {
                    Text(
                        problem,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFFF9800),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Button(onClick = { vm.startGame() }, enabled = problem == null, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Filled.Replay, contentDescription = null)
                    Text(" Play Again", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = { vm.backToRoom() }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                    Icon(Icons.Filled.Tune, contentDescription = null)
                    Text(" Change Mode or Teams", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Text(
                    "Waiting for the host to start a new round…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(onClick = onLeave, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Text(" Leave", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private fun partyHeadline(vm: MultiplayerViewModel): Pair<String, Color?>? {
    val r = vm.party.result ?: return null
    if (vm.mode == PartyMode.CLASSIC) return null
    if (vm.mode == PartyMode.DUEL) {
        if (r.reason == "left") return "Your rival left the game" to null
        return when (r.winnerId) {
            vm.myId -> "You won the duel!" to Color(0xFF4CAF50)
            "" -> "It's a draw!" to null
            else -> "${vm.partyPlayer(r.winnerId)?.name ?: "Your rival"} won the duel" to null
        }
    }
    if (vm.mode == PartyMode.RACE) {
        return when (r.winnerId) {
            vm.myId -> "You won the race!" to Color(0xFF4CAF50)
            "", null -> "It's a tie at the top!" to null
            else -> "${vm.partyPlayer(r.winnerId)?.name ?: "A rival"} won the race" to null
        }
    }
    val w = r.winnerTeam ?: -1
    if (w < 0) return "It's a draw!" to null
    val c = Color(PartyTeams.colors[w].toColorInt())
    return (if (w == vm.myTeam) "Your team won!" else "${PartyTeams.names[w]} won") to c
}

@Composable
private fun RankBadge(rank: Int) {
    val color = when (rank) {
        1 -> Color(0xFFFFC107)
        2 -> Color(0xFF9E9E9E)
        3 -> Color(0xFF8D6E63)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text("$rank", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = color)
}
