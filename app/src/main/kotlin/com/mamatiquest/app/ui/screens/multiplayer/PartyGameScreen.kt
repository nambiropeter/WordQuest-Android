package com.mamatiquest.app.ui.screens.multiplayer

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import com.mamatiquest.app.ui.components.detectWordDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.sp
import com.mamatiquest.app.models.GameTheme
import com.mamatiquest.app.models.PartyGrid
import com.mamatiquest.app.models.PartyMode
import com.mamatiquest.app.models.PartyReactions
import com.mamatiquest.app.models.PartyRoundKind
import com.mamatiquest.app.models.PartyTeams
import com.mamatiquest.app.models.toColorInt
import com.mamatiquest.app.services.PartyHost
import com.mamatiquest.app.ui.theme.MultiplayerGradient
import com.mamatiquest.app.ui.theme.brush
import com.mamatiquest.app.ui.theme.sfSymbolToIcon
import com.mamatiquest.app.viewmodels.MultiplayerViewModel
import com.mamatiquest.app.viewmodels.PartyState
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.roundToInt

private fun teamColor(t: Int) = Color(PartyTeams.colors[if (t == 1) 1 else 0].toColorInt())
private val Green = Color(0xFF4CAF50)
private val Red = Color(0xFFF44336)

/**
 * In-game screen for the party modes (Android counterpart to iOS's
 * `PartyGameView`), built from the same pieces as [MultiplayerGameScreen]:
 * score capsules, timer bar, question card, option rows.
 */
@Composable
fun PartyGameScreen(vm: MultiplayerViewModel) {
    val p = vm.party
    val theme: GameTheme = when (p.stage) {
        PartyState.Stage.PICK -> MultiplayerViewModel.MIXED_THEME
        PartyState.Stage.ROUND_INTRO -> vm.theme(p.roundInfo?.themeId)
        PartyState.Stage.BATTLE -> vm.classicTheme
        else -> vm.theme(p.question?.themeId)
    }
    Box(modifier = Modifier.fillMaxSize().background(theme.primaryColor.copy(alpha = 0.06f))) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ScoreStrip(vm, theme.primaryColor)
            if (vm.mode == PartyMode.TUG) RopeBar(p.rope)
            Box(modifier = Modifier.weight(1f)) {
                when (p.stage) {
                    PartyState.Stage.PICK -> PickStage(vm)
                    PartyState.Stage.ROUND_INTRO -> RoundIntro(vm)
                    PartyState.Stage.QUESTION, PartyState.Stage.REVEAL -> QuestionStage(vm, theme)
                    PartyState.Stage.ROUND_END -> RoundEnd(vm)
                    PartyState.Stage.BATTLE -> BattleStage(vm)
                }
            }
            ReactionBar(vm)
        }
        Column(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 60.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            p.floating.forEach { f ->
                Surface(shape = RoundedCornerShape(50), shadowElevation = 4.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(vm.partyPlayer(f.playerId)?.name ?: "", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(f.text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black)
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberNowMs(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(100)
        }
    }
    return now
}

/** Same look as MultiplayerGameScreen's timer bar, driven by a deadline. */
@Composable
private fun DeadlineBar(endsAtMs: Long, totalSeconds: Double, tint: Color) {
    val now = rememberNowMs()
    val left = ((endsAtMs - now) / 1000.0).coerceAtLeast(0.0)
    val fraction = if (totalSeconds > 0) (left / totalSeconds).toFloat().coerceIn(0f, 1f) else 0f
    Box(modifier = Modifier.fillMaxWidth().height(8.dp).background(Color.Gray.copy(alpha = 0.15f), RoundedCornerShape(50))) {
        Box(
            modifier = Modifier.fillMaxWidth(fraction).height(8.dp)
                .background(if (left <= 3) Color.Red else tint, RoundedCornerShape(50)),
        )
    }
}

@Composable
private fun ScoreCapsule(label: String, score: Int, tint: Color, mine: Boolean, streak: Int = 0, gained: Int? = null) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (mine) tint.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
            Text("$score", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black, color = tint)
            if (streak >= 2) {
                Icon(Icons.Filled.LocalFireDepartment, contentDescription = null, tint = Color(0xFFFF9800), modifier = Modifier.size(14.dp))
                Text("$streak", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFFFF9800))
            }
            if (gained != null && gained != 0) {
                Text(if (gained > 0) "+$gained" else "$gained", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Black,
                    color = if (gained > 0) Green else Red)
            }
        }
    }
}

@Composable
private fun ScoreStrip(vm: MultiplayerViewModel, tint: Color) {
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (vm.mode.isTeamMode) {
            for (t in 0..1) ScoreCapsule(PartyTeams.names[t], vm.teamScore(t), teamColor(t), vm.myTeam == t)
        } else if (vm.mode == PartyMode.RACE) {
            // Leader first, each racer in their word colour.
            vm.partyPlayers.sortedByDescending { vm.party.scores[it.id] ?: 0 }.forEach { p ->
                ScoreCapsule(p.name, vm.party.scores[p.id] ?: 0, Color(vm.claimColorHex(p.id).toColorInt()), p.id == vm.myId)
            }
        } else {
            vm.partyPlayers.forEach { p ->
                ScoreCapsule(
                    p.name, vm.party.scores[p.id] ?: 0, tint, p.id == vm.myId, vm.party.streaks[p.id] ?: 0,
                    if (vm.party.stage == PartyState.Stage.REVEAL) vm.party.reveal?.gained?.get(p.id) else null,
                )
            }
        }
    }
}

@Composable
private fun RopeBar(rope: Int) {
    val fraction by animateFloatAsState(rope.toFloat() / PartyHost.TUG_GOAL, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "rope")
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(28.dp)) {
        val half = maxWidth / 2
        Row(modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(50))) {
            Box(modifier = Modifier.weight(1f).fillMaxSize().background(teamColor(0).copy(alpha = 0.25f)))
            Box(modifier = Modifier.weight(1f).fillMaxSize().background(teamColor(1).copy(alpha = 0.25f)))
        }
        Box(modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 10.dp).height(6.dp)
            .background(Color(0xFF8D6E63).copy(alpha = 0.7f), RoundedCornerShape(50)))
        Box(
            modifier = Modifier.align(Alignment.Center).offset(x = (half - 14.dp) * fraction).size(22.dp)
                .background(Color.White, CircleShape).padding(2.dp)
                .background(if (rope < 0) teamColor(0) else if (rope > 0) teamColor(1) else Color(0xFFFFC107), CircleShape),
        )
    }
}

@Composable
private fun PickStage(vm: MultiplayerViewModel) {
    val pick = vm.party.pick
    val kind = PartyRoundKind.of(pick?.roundKind)
    val mine = pick?.chooserId == vm.myId
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        DeadlineBar(vm.party.pickEndsMs, (pick?.seconds ?: 10).toDouble(), MaterialTheme.colorScheme.primary)
        Text("Round ${(pick?.round ?: 0) + 1} · ${kind.title}", style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (mine) "Pick the theme for this round" else "${vm.partyPlayer(pick?.chooserId)?.name ?: "Your rival"} is picking the theme…",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
        )
        (pick?.themeIds ?: emptyList()).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { id ->
                    val t = vm.theme(id)
                    Surface(
                        onClick = { vm.partyPick(id) },
                        enabled = mine,
                        shape = RoundedCornerShape(18.dp),
                        color = Color.Transparent,
                        modifier = Modifier.weight(1f).height(96.dp).alpha(if (mine) 1f else 0.55f)
                            .background(if (id == "mixed") MultiplayerGradient else t.brush(), RoundedCornerShape(18.dp)),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(if (id == "mixed") Icons.Filled.AutoAwesome else sfSymbolToIcon(t.icon), contentDescription = null, tint = Color.White)
                            Text(t.name, color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RoundIntro(vm: MultiplayerViewModel) {
    val info = vm.party.roundInfo
    val kind = PartyRoundKind.of(info?.roundKind)
    val t = vm.theme(info?.themeId)
    Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
        Box(modifier = Modifier.size(96.dp).background(t.brush(), CircleShape), contentAlignment = Alignment.Center) {
            Icon(if (info?.themeId == "mixed") Icons.Filled.AutoAwesome else sfSymbolToIcon(t.icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(44.dp))
        }
        if (vm.mode == PartyMode.DUEL) {
            Text("Round ${(info?.round ?: 0) + 1} of 3", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(kind.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
        Text(t.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(kind.blurb, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        if ((info?.multiplier ?: 1) > 1) {
            Surface(shape = RoundedCornerShape(50), color = Color(0xFFFFC107).copy(alpha = 0.3f)) {
                Text("Double Points", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun RoundEnd(vm: MultiplayerViewModel) {
    val ranked = vm.partyPlayers.sortedByDescending { vm.party.scores[it.id] ?: 0 }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("End of Round ${(vm.party.roundInfo?.round ?: 0) + 1}", style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Black, modifier = Modifier.padding(top = 24.dp))
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), modifier = Modifier.fillMaxWidth()) {
            Column {
                ranked.forEachIndexed { i, p ->
                    Row(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(p.name, fontWeight = FontWeight.SemiBold)
                        if (p.id == vm.myId) Text("  (You)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.weight(1f))
                        Text("${vm.party.scores[p.id] ?: 0}", fontWeight = FontWeight.Black)
                    }
                    if (i < ranked.size - 1) HorizontalDivider()
                }
            }
        }
        Text("Next round starting…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun QuestionStage(vm: MultiplayerViewModel, theme: GameTheme) {
    val q = vm.party.question ?: return
    val revealed = vm.party.stage == PartyState.Stage.REVEAL
    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when {
            revealed -> Box(modifier = Modifier.fillMaxWidth().height(8.dp).background(Color.Gray.copy(alpha = 0.15f), RoundedCornerShape(50)))
            q.stealEndsMs != null -> DeadlineBar(q.stealEndsMs, 6.0, Color(0xFFFF9800))
            q.buzzEndsMs != null -> DeadlineBar(q.buzzEndsMs, 6.0, Color(0xFFFF9800))
            else -> DeadlineBar(q.startedAtMs + q.seconds * 1000L, q.seconds.toDouble(), theme.primaryColor)
        }
        Text(
            "${q.kind.title} · Question ${q.index + 1} of ${q.count} · ${theme.name}" + if (q.multiplier > 1) " · Double Points" else "",
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.fillMaxWidth(), contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text(q.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    q.options.forEachIndexed { i, option -> PartyOption(vm, q, i, option, revealed, theme) }
                }
            }
        }
        StatusLine(vm, q, revealed)
        if (q.kind == PartyRoundKind.STEAL && !revealed && q.buzzerId == null) {
            Button(onClick = { vm.partyBuzz() }, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Filled.NotificationsActive, contentDescription = null)
                Text(" Buzz In", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun PartyOption(vm: MultiplayerViewModel, q: PartyState.Question, index: Int, option: String, revealed: Boolean, theme: GameTheme) {
    val isSelected = q.myChoice == index
    val isCorrect = revealed && index == vm.party.reveal?.correct
    val pickedByMe = vm.party.reveal?.picks?.get(vm.myId) == index
    val pickers = vm.partyPlayers.filter { it.id != vm.myId && vm.party.reveal?.picks?.get(it.id) == index }.map { it.name }
    val crossedOut = index in q.disabled
    val canAnswer = !revealed && q.myChoice == null && !crossedOut &&
        (q.kind != PartyRoundKind.STEAL || (q.buzzerId == vm.myId && q.stealerId == null) || q.stealerId == vm.myId)
    val background = when {
        !revealed -> if (isSelected) theme.primaryColor.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface
        isCorrect -> Green.copy(alpha = 0.25f)
        isSelected || pickedByMe -> Red.copy(alpha = 0.25f)
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(
        onClick = { vm.partyAnswer(index) },
        enabled = canAnswer,
        shape = RoundedCornerShape(14.dp),
        color = background,
        modifier = Modifier.fillMaxWidth().alpha(if (crossedOut) 0.4f else 1f),
    ) {
        Row(modifier = Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(option, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                    textDecoration = if (crossedOut) TextDecoration.LineThrough else null)
                if (revealed && pickers.isNotEmpty()) {
                    Text(pickers.joinToString(", "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (isCorrect) Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Green)
            else if (revealed && (isSelected || pickedByMe)) Icon(Icons.Filled.Cancel, contentDescription = null, tint = Red)
        }
    }
}

@Composable
private fun StatusLine(vm: MultiplayerViewModel, q: PartyState.Question, revealed: Boolean) {
    val gained = vm.party.reveal?.gained?.get(vm.myId)
    val style = MaterialTheme.typography.bodySmall
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        revealed -> {
            val text = when {
                gained != null && gained > 0 -> if (vm.mode == PartyMode.TUG) "Correct! You pulled for your team" else "Correct! +$gained"
                gained != null && gained < 0 -> "Wrong answer $gained"
                vm.party.reveal?.picks?.containsKey(vm.myId) == true -> "Not quite"
                q.kind == PartyRoundKind.STEAL -> "No one got this one"
                else -> "Time's up"
            }
            Text(text, style = style, fontWeight = FontWeight.SemiBold, color = if ((gained ?: 0) > 0) Green else dim)
        }
        q.kind == PartyRoundKind.STEAL -> {
            val text = when {
                q.stealerId != null -> if (q.stealerId == vm.myId) "Your chance to steal! Pick the right answer." else "${vm.partyPlayer(q.stealerId)?.name ?: "Your rival"} is trying to steal…"
                q.buzzerId != null -> if (q.buzzerId == vm.myId) "You buzzed in! Answer now." else "${vm.partyPlayer(q.buzzerId)?.name ?: "Your rival"} buzzed in…"
                else -> "Buzz in first to answer"
            }
            Text(text, style = style, fontWeight = FontWeight.SemiBold, color = dim)
        }
        q.myChoice != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Text("Waiting for other players… (${q.locked.size}/${vm.partyPlayers.size} answered)", style = style, fontWeight = FontWeight.SemiBold, color = dim)
        }
        q.locked.isNotEmpty() -> Text("${q.locked.size}/${vm.partyPlayers.size} answered", style = style, fontWeight = FontWeight.SemiBold, color = dim)
    }
}

@Composable
private fun ReactionBar(vm: MultiplayerViewModel) {
    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PartyReactions.all.forEach { (id, label) ->
            Surface(onClick = { vm.partyReact(id) }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp))
            }
        }
    }
}

// region Word Battle

private const val N = PartyGrid.SIZE

@Composable
private fun BattleStage(vm: MultiplayerViewModel) {
    val battle = vm.party.battle ?: return
    var selection by remember { mutableStateOf(listOf<Int>()) }
    val measurer = rememberTextMeasurer()
    val letterColor = MaterialTheme.colorScheme.onSurface
    val mine = Color(vm.claimColorHex(vm.myId).toColorInt())

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DeadlineBar(battle.endsAtMs, PartyHost.BATTLE_SECONDS.toDouble(), mine)
        Text("${battle.claims.size} of ${battle.words.size} words found · drag across a word to claim it",
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        // On a wide screen the height is the limit, or the grid runs off the bottom.
        val maxSide = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = maxSide),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp)) {
                val cellPx = constraints.maxWidth.toFloat() / N
                Canvas(
                    modifier = Modifier.fillMaxSize().pointerInput(battle.rows) {
                        var start = -1
                        detectWordDrag(
                            onStart = { pos ->
                                start = cellAt(pos, cellPx)
                                selection = if (start >= 0) listOf(start) else emptyList()
                            },
                            onMove = { pos ->
                                if (start >= 0) {
                                    val next = straightLine(start, pos, cellPx)
                                    if (next.size != selection.size && next.size > 1) com.mamatiquest.app.services.HapticsManager.selection()
                                    selection = next
                                }
                            },
                            onEnd = {
                                val sel = selection
                                selection = emptyList()
                                if (sel.size >= 3) {
                                    val spelled = PartyGrid.spell(sel, battle.rows)
                                    val word = battle.words.firstOrNull { it == spelled || it == spelled.reversed() }
                                    if (word != null && !battle.claims.containsKey(word)) vm.partyClaim(word, sel)
                                }
                            },
                            onCancel = { selection = emptyList() },
                        )
                    },
                ) {
                    fun center(idx: Int) = Offset((idx % N + 0.5f) * cellPx, (idx / N + 0.5f) * cellPx)
                    battle.claims.values.forEach { c ->
                        if (c.cells.isNotEmpty()) drawLine(Color(vm.claimColorHex(c.playerId).toColorInt()).copy(alpha = 0.4f), center(c.cells.first()), center(c.cells.last()),
                            strokeWidth = cellPx * 0.78f, cap = StrokeCap.Round)
                    }
                    if (selection.size > 1) drawLine(mine.copy(alpha = 0.5f), center(selection.first()), center(selection.last()),
                        strokeWidth = cellPx * 0.78f, cap = StrokeCap.Round)
                    val style = TextStyle(color = letterColor, fontSize = (cellPx * 0.46f / density).sp, fontWeight = FontWeight.Bold)
                    for (r in 0 until N) for (c in 0 until N) {
                        val ch = battle.rows.getOrNull(r)?.getOrNull(c)?.toString() ?: continue
                        val layout = measurer.measure(ch, style)
                        drawText(layout, topLeft = Offset((c + 0.5f) * cellPx - layout.size.width / 2f, (r + 0.5f) * cellPx - layout.size.height / 2f))
                    }
                }
            }
        }
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            battle.words.forEach { word ->
                val claimer = vm.partyPlayer(battle.claims[word]?.playerId)
                Surface(shape = RoundedCornerShape(50),
                    color = claimer?.let { Color(vm.claimColorHex(it.id).toColorInt()).copy(alpha = 0.2f) } ?: MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
                    Text(word, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        textDecoration = if (claimer != null) TextDecoration.LineThrough else null,
                        color = if (claimer != null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
    }
}

private fun cellAt(p: Offset, cell: Float): Int {
    val c = (p.x / cell).toInt()
    val r = (p.y / cell).toInt()
    return if (r in 0 until N && c in 0 until N) r * N + c else -1
}

/** Cells from [start] toward [p], snapped to the nearest of 8 directions (same as iOS). */
private fun straightLine(start: Int, p: Offset, cell: Float): List<Int> {
    val r0 = start / N
    val c0 = start % N
    val dx = p.x / cell - (c0 + 0.5f)
    val dy = p.y / cell - (r0 + 0.5f)
    val length = max(abs(dx), abs(dy)).roundToInt()
    if (length == 0) return listOf(start)
    val octant = (atan2(dy, dx) / (Math.PI / 4)).roundToInt()
    val dirs = listOf(0 to 1, 1 to 1, 1 to 0, 1 to -1, 0 to -1, -1 to -1, -1 to 0, -1 to 1)
    val (dr, dc) = dirs[(octant + 8) % 8]
    val cells = mutableListOf<Int>()
    for (k in 0..length) {
        val r = r0 + dr * k
        val c = c0 + dc * k
        if (r !in 0 until N || c !in 0 until N) break
        cells += r * N + c
    }
    return cells
}

// endregion
