package com.mamatiquest.app.services

import android.os.Handler
import android.os.Looper
import com.mamatiquest.app.data.ContentStore
import com.mamatiquest.app.models.PartyGrid
import com.mamatiquest.app.models.PartyMode
import com.mamatiquest.app.models.PartyMsg
import com.mamatiquest.app.models.PartyPlayer
import com.mamatiquest.app.models.PartyReactions
import com.mamatiquest.app.models.PartyRoundKind
import com.mamatiquest.app.models.PartyStat
import com.mamatiquest.app.models.PlayerInfo
import com.mamatiquest.app.models.TriviaDifficulty
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Authoritative engine for the party modes, run only on the host's phone — a
 * line-by-line port of iOS `PartyHost.swift`; keep the rules in sync. Inputs
 * arrive via [handle]; every output goes through [emit], which the view model
 * sends to guests *and* applies to its own state.
 */
class PartyHost(
    val hostId: String,
    hostName: String,
    private val contentStore: ContentStore,
    private val emit: (PartyMsg) -> Unit,
) {
    data class Settings(val mode: PartyMode = PartyMode.CLASSIC, val themeIds: List<String> = emptyList(), val draft: Boolean = true)

    private enum class Phase { LOBBY, PICKING, ROUND_INTRO, QUESTION, BUZZ_OPEN, BUZZ_ANSWER, STEAL_OPEN, REVEAL, ROUND_END, BATTLE, OVER }
    private data class RoundPlan(val kind: PartyRoundKind, val count: Int, val seconds: Int, val multiplier: Int)
    private data class LiveQuestion(val text: String, val options: List<String>, val correct: Int, val difficulty: TriviaDifficulty)
    private data class Answer(val choice: Int, val ms: Int)

    companion object {
        const val TUG_GOAL = 50
        const val TUG_MAX_QUESTIONS = 20
        const val BATTLE_SECONDS = 150
        val MAX_PLAYERS = LocalMultiplayerService.MAX_PEERS
    }

    private val duelRounds = listOf(
        RoundPlan(PartyRoundKind.SPEED, 4, 12, 1),
        RoundPlan(PartyRoundKind.STEAL, 4, 10, 1),
        RoundPlan(PartyRoundKind.FINAL, 3, 15, 2),
    )

    var players = listOf(PartyPlayer(hostId, hostName, 0, null)); private set
    var settings = Settings(); private set

    private val handler = Handler(Looper.getMainLooper())
    private var phase = Phase.LOBBY
    private var matchId = 0
    private var phaseToken = 0

    private var scores = mutableMapOf<String, Int>()
    private var streaks = mutableMapOf<String, Int>()
    private var stats = mutableMapOf<String, PartyStat>()
    private val usedQuestions = mutableSetOf<String>()
    private var round = 0
    private var qid = 0
    private var qIndex = 0
    private var roundQuestions = listOf<LiveQuestion>()
    private var roundThemes = listOf<String>()
    private var current: LiveQuestion? = null
    private var questionStart = 0L
    private var answers = mutableMapOf<String, Answer>()
    private var buzzerId: String? = null
    private var stealerId: String? = null
    private var disabled = listOf<Int>()
    private var chooserId: String? = null
    private var pickOptions = listOf<String>()
    private var rope = 0
    private var tugAsked = 0
    private var gridRows = listOf<String>()
    private var gridWords = listOf<String>()
    private val claims = mutableMapOf<String, String>()

    val isInLobby get() = phase == Phase.LOBBY || phase == Phase.OVER

    // region Lobby

    fun broadcastRoom(reason: String? = null) = emit(
        PartyMsg("room", players = players, mode = settings.mode, themeIds = settings.themeIds, draft = settings.draft, reason = reason),
    )

    fun update(change: (Settings) -> Settings) {
        settings = change(settings)
        if (settings.mode == PartyMode.CLASSIC) players = players.filterNot { it.isBot }
        if (settings.mode == PartyMode.DUEL) {
            while (players.size > 2 && players.any { it.isBot }) {
                val bot = players.indexOfLast { it.isBot }
                players = players.toMutableList().also { it.removeAt(bot) }
            }
        }
        broadcastRoom()
    }

    /** Mirrors the room's human roster (the classic players list), keeping bots and team picks. */
    fun sync(humans: List<PlayerInfo>) {
        if (!isInLobby) return
        val ids = humans.map { it.id }.toSet()
        players = players.filter { it.isBot || it.id in ids || it.id == hostId }
        for (h in humans) {
            val i = players.indexOfFirst { it.id == h.id }
            if (i >= 0) {
                players = players.toMutableList().also { it[i] = it[i].copy(name = h.name) }
            } else {
                // A friend joining takes a bot's seat when the room is full for this mode.
                val limit = if (settings.mode == PartyMode.DUEL) 2 else MAX_PLAYERS
                if (players.size >= limit) {
                    val bot = players.indexOfLast { it.isBot }
                    if (bot >= 0) players = players.toMutableList().also { it.removeAt(bot) }
                }
                players = players + PartyPlayer(h.id, h.name, smallerTeam(), null)
            }
        }
        broadcastRoom()
    }

    fun remove(playerId: String) {
        if (players.none { it.id == playerId }) return
        players = players.filterNot { it.id == playerId }
        if (isInLobby) return broadcastRoom()
        emit(PartyMsg("playerLeft", playerId = playerId))
        val over = when (settings.mode) {
            PartyMode.DUEL -> true
            PartyMode.RACE -> players.size < 2
            else -> !(0..1).all { t -> players.any { it.teamIndex == t } }
        }
        if (over) finish("left")
    }

    fun addBot() {
        if (!isInLobby || settings.mode == PartyMode.CLASSIC) return
        val limit = if (settings.mode == PartyMode.DUEL) 2 else MAX_PLAYERS
        if (players.size >= limit) return
        val names = listOf("Quizbot", "Brainy", "Sparky", "Professor", "Turbo", "Echo", "Nova")
        val n = players.count { it.isBot }
        players = players + PartyPlayer("bot-" + UUID.randomUUID().toString().take(6), names[n % names.size], smallerTeam(), true)
        broadcastRoom()
    }

    fun removeBot(id: String) {
        if (!isInLobby) return
        players = players.filterNot { it.id == id && it.isBot }
        broadcastRoom()
    }

    fun setTeam(playerId: String, team: Int) {
        if (!isInLobby) return
        players = players.map { if (it.id == playerId) it.copy(team = if (team == 1) 1 else 0) else it }
        broadcastRoom()
    }

    private fun smallerTeam(): Int {
        val zero = players.count { it.teamIndex == 0 }
        val one = players.count { it.teamIndex == 1 }
        return if (one < zero) 1 else 0
    }

    fun startProblem(outdated: List<String>): String? {
        if (settings.mode != PartyMode.CLASSIC && outdated.isNotEmpty()) {
            return "${outdated.joinToString(", ")} needs to update WordQuest to play ${settings.mode.title}. Classic works for everyone."
        }
        return when (settings.mode) {
            PartyMode.CLASSIC -> null
            PartyMode.DUEL -> if (players.size == 2) null else "A duel needs exactly 2 players. Wait for a friend or add a bot."
            PartyMode.RACE -> if (players.size >= 2) null else "A race needs at least 2 players. Wait for friends or add a bot."
            else -> if ((0..1).all { t -> players.any { it.teamIndex == t } }) null else "Each team needs at least one player."
        }
    }

    // endregion

    // region Match flow

    fun start() {
        if (settings.mode == PartyMode.CLASSIC || !isInLobby) return
        matchId++
        scores = players.associate { it.id to 0 }.toMutableMap()
        streaks = scores.toMutableMap()
        stats = players.associate { it.id to PartyStat.empty(it.id) }.toMutableMap()
        round = 0; qid = 0; rope = 0; tugAsked = 0; claims.clear()
        broadcastRoom()
        when (settings.mode) {
            PartyMode.DUEL -> if (settings.draft) beginPick() else startRound("mixed")
            PartyMode.TUG -> startRound("mixed")
            PartyMode.BATTLE, PartyMode.RACE -> startBattle()
            PartyMode.CLASSIC -> Unit
        }
    }

    fun stop() {
        matchId++
        phase = Phase.LOBBY
        handler.removeCallbacksAndMessages(null)
    }

    private val selectedThemes get() = settings.themeIds.ifEmpty { contentStore.themes.map { it.id } }

    private fun beginPick() {
        phase = Phase.PICKING
        val ids = players.map { it.id }
        chooserId = when (round) {
            0 -> if (ids.size > 1) ids[1] else ids[0]
            1 -> ids[0]
            else -> {
                val sorted = ids.sortedBy { scores[it] ?: 0 }
                if ((scores[sorted.first()] ?: 0) == (scores[sorted.last()] ?: 0)) ids.last() else sorted.first()
            }
        }
        val options = selectedThemes.shuffled().take(3).toMutableList()
        if (selectedThemes.size > 1) options += "mixed"
        pickOptions = options
        val seconds = 10
        emit(PartyMsg("pickStart", round = round, roundKind = duelRounds[round].kind.wire, chooserId = chooserId, themeIds = options, seconds = seconds))
        val token = nextToken()
        after(seconds + 0.5) { if (phaseToken == token && phase == Phase.PICKING) startRound(options.random()) }
        val chooser = player(chooserId)
        if (chooser != null && chooser.isBot) {
            after(1.5 + Math.random() * 1.5) {
                if (phaseToken == token) handle(PartyMsg("pick", themeId = options.random()), chooser.id)
            }
        }
    }

    private val plan: RoundPlan
        get() = if (settings.mode == PartyMode.TUG) RoundPlan(PartyRoundKind.TUG, TUG_MAX_QUESTIONS, 10, 1)
        else duelRounds[round.coerceAtMost(duelRounds.size - 1)]

    private fun drawQuestions(count: Int, difficulties: Set<TriviaDifficulty>): List<LiveQuestion> {
        var candidates = roundThemes.flatMap { contentStore.questions(it) }.filter { it.q !in usedQuestions && it.options.size >= 2 }
        val preferred = candidates.filter { it.difficulty in difficulties }
        if (preferred.size >= count) candidates = preferred
        return candidates.shuffled().take(count).map { d ->
            usedQuestions += d.q
            val order = d.options.indices.shuffled()
            LiveQuestion(d.q, order.map { d.options[it] }, order.indexOf(d.answer).coerceAtLeast(0), d.difficulty)
        }
    }

    private fun startRound(themeId: String) {
        phase = Phase.ROUND_INTRO
        val plan = plan
        roundThemes = if (themeId == "mixed") selectedThemes else listOf(themeId)
        val difficulties = when (plan.kind) {
            PartyRoundKind.SPEED, PartyRoundKind.TUG -> setOf(TriviaDifficulty.easy, TriviaDifficulty.medium)
            PartyRoundKind.STEAL -> setOf(TriviaDifficulty.medium)
            PartyRoundKind.FINAL -> setOf(TriviaDifficulty.medium, TriviaDifficulty.hard)
        }
        roundQuestions = drawQuestions(plan.count, difficulties)
        qIndex = 0
        emit(PartyMsg("roundStart", round = round, roundKind = plan.kind.wire, themeId = themeId, count = roundQuestions.size, multiplier = plan.multiplier))
        val token = nextToken()
        after(3.0) { if (phaseToken == token) nextQuestion() }
    }

    private fun nextQuestion() {
        if (qIndex >= roundQuestions.size) return endRound()
        val q = roundQuestions[qIndex]
        current = q
        qid++
        answers = mutableMapOf()
        buzzerId = null; stealerId = null; disabled = emptyList()
        questionStart = System.currentTimeMillis()
        val plan = plan
        phase = if (plan.kind == PartyRoundKind.STEAL) Phase.BUZZ_OPEN else Phase.QUESTION
        val themeId = if (roundThemes.size == 1) roundThemes[0] else "mixed"
        emit(PartyMsg("question", qid = qid, round = round, roundKind = plan.kind.wire, index = qIndex, count = roundQuestions.size,
            text = q.text, options = q.options, seconds = plan.seconds, multiplier = plan.multiplier, themeId = themeId))
        val token = nextToken()
        after(plan.seconds + 0.6) {
            if (phaseToken != token) return@after
            if (phase == Phase.QUESTION) resolveSimultaneous()
            else if (phase == Phase.BUZZ_OPEN) reveal(emptyMap(), emptyMap())
        }
        scheduleBots()
    }

    // endregion

    // region Inputs

    fun handle(msg: PartyMsg, playerId: String) {
        when (msg.type) {
            "pick" -> {
                val id = msg.themeId ?: return
                if (phase == Phase.PICKING && playerId == chooserId && id in pickOptions) startRound(id)
            }
            "answer" -> {
                if (msg.qid != qid) return
                val choice = msg.choice ?: return
                // Elapsed time from the host's own clock, so a modified client can't claim an instant answer.
                val ms = (System.currentTimeMillis() - questionStart).toInt().coerceAtMost(plan.seconds * 1000)
                answer(playerId, choice, ms)
            }
            "buzz" -> if (msg.qid == qid && phase == Phase.BUZZ_OPEN && player(playerId) != null) buzz(playerId)
            "claim" -> {
                if (phase != Phase.BATTLE) return
                claim(playerId, msg.word ?: return, msg.cells ?: return)
            }
            "reaction" -> {
                val tag = msg.tag ?: return
                if (PartyReactions.all.any { it.first == tag }) emit(PartyMsg("reaction", playerId = playerId, tag = tag))
            }
            "setTeam" -> setTeam(playerId, msg.team ?: 0)
        }
    }

    private fun answer(playerId: String, choice: Int, ms: Int) {
        when {
            phase == Phase.QUESTION -> {
                if (answers.containsKey(playerId) || player(playerId) == null) return
                answers[playerId] = Answer(choice, max(0, ms))
                emit(PartyMsg("lockedIn", playerId = playerId, qid = qid))
                if (answers.size >= players.size) {
                    val token = nextToken()
                    after(0.5) { if (phaseToken == token) resolveSimultaneous() }
                }
            }
            phase == Phase.BUZZ_ANSWER && playerId == buzzerId -> resolveBuzz(choice, ms)
            phase == Phase.STEAL_OPEN && playerId == stealerId -> resolveSteal(choice, ms)
        }
    }

    private fun buzz(playerId: String) {
        phase = Phase.BUZZ_ANSWER
        buzzerId = playerId
        questionStart = System.currentTimeMillis()
        emit(PartyMsg("buzzed", playerId = playerId, qid = qid, seconds = 6))
        val token = nextToken()
        after(6.6) { if (phaseToken == token && phase == Phase.BUZZ_ANSWER) resolveBuzz(-1, 6000) }
        val bot = player(playerId)
        if (bot != null && bot.isBot) {
            after(1.2 + Math.random() * 1.4) {
                val q = current
                if (phaseToken == token && q != null) answer(bot.id, botChoice(q, 0.62), 1800)
            }
        }
    }

    // endregion

    // region Scoring

    private fun noteStreak(id: String) {
        val s = streaks[id] ?: 0
        stats[id]?.let { if (s > it.bestStreak) it.bestStreak = s }
    }

    private fun resolveSimultaneous() {
        val q = current ?: return
        if (phase != Phase.QUESTION) return
        phase = Phase.REVEAL
        val plan = plan
        val limit = plan.seconds * 1000.0
        val gained = mutableMapOf<String, Int>()
        val picks = mutableMapOf<String, Int>()
        val firstCorrect = answers.filter { it.value.choice == q.correct }.minByOrNull { it.value.ms }?.key
        val pulls = mutableMapOf(0 to mutableListOf<Int>(), 1 to mutableListOf<Int>())

        for (p in players) {
            val a = answers[p.id]
            if (a == null) {
                streaks[p.id] = 0
                pulls.getValue(p.teamIndex) += 0
                continue
            }
            picks[p.id] = a.choice
            stats[p.id]?.let { it.answered++ }
            val speed = max(0.0, 1 - a.ms / limit)
            if (a.choice == q.correct) {
                streaks[p.id] = (streaks[p.id] ?: 0) + 1
                stats[p.id]?.let { it.correct++; it.totalMs += a.ms }
                noteStreak(p.id)
                if (plan.kind == PartyRoundKind.TUG) {
                    val pull = 5 + (5 * speed).roundToInt()
                    pulls.getValue(p.teamIndex) += pull
                    gained[p.id] = pull * 10
                } else {
                    var points = 100 + (100 * speed).roundToInt()
                    if (p.id == firstCorrect && answers.size > 1) points += 25
                    if ((streaks[p.id] ?: 0) >= 3) points += 25
                    gained[p.id] = points * plan.multiplier
                }
            } else {
                streaks[p.id] = 0
                pulls.getValue(p.teamIndex) += 0
            }
        }
        if (plan.kind == PartyRoundKind.TUG) {
            tugAsked++
            fun avg(xs: List<Int>) = if (xs.isEmpty()) 0.0 else xs.sum().toDouble() / xs.size
            rope += ((avg(pulls.getValue(1)) - avg(pulls.getValue(0))) * 1.5).roundToInt()
            rope = rope.coerceIn(-TUG_GOAL, TUG_GOAL)
        }
        reveal(gained, picks)
    }

    private fun resolveBuzz(choice: Int, ms: Int) {
        val q = current ?: return
        val buzzer = buzzerId ?: return
        stats[buzzer]?.let { it.answered++ }
        if (choice == q.correct) {
            streaks[buzzer] = (streaks[buzzer] ?: 0) + 1
            stats[buzzer]?.let { it.correct++; it.totalMs += ms }
            noteStreak(buzzer)
            reveal(mapOf(buzzer to 200), mapOf(buzzer to choice))
            return
        }
        streaks[buzzer] = 0
        scores[buzzer] = (scores[buzzer] ?: 0) - 50
        val stealer = players.firstOrNull { it.id != buzzer }?.id
            ?: return reveal(mapOf(buzzer to -50), mapOf(buzzer to choice), setOf(buzzer))
        phase = Phase.STEAL_OPEN
        stealerId = stealer
        disabled = if (choice >= 0) listOf(choice) else emptyList()
        answers = mutableMapOf(buzzer to Answer(choice, ms))
        questionStart = System.currentTimeMillis()
        emit(PartyMsg("stealOpen", playerId = stealer, qid = qid, disabled = disabled, seconds = 6, scores = scores.toMap()))
        val token = nextToken()
        after(6.6) { if (phaseToken == token && phase == Phase.STEAL_OPEN) resolveSteal(-1, 6000) }
        val bot = player(stealer)
        if (bot != null && bot.isBot) {
            after(1.5 + Math.random() * 1.5) {
                if (phaseToken != token) return@after
                var c = botChoice(q, 0.6)
                if (c in disabled) c = q.correct
                answer(bot.id, c, 2000)
            }
        }
    }

    private fun resolveSteal(choice: Int, ms: Int) {
        val q = current ?: return
        val stealer = stealerId ?: return
        val buzzer = buzzerId ?: return
        val picks = mutableMapOf(buzzer to (answers[buzzer]?.choice ?: -1))
        val gained = mutableMapOf(buzzer to -50)
        if (choice >= 0) {
            picks[stealer] = choice
            stats[stealer]?.let { it.answered++ }
        }
        if (choice == q.correct) {
            gained[stealer] = 150
            streaks[stealer] = (streaks[stealer] ?: 0) + 1
            stats[stealer]?.let { it.correct++; it.steals++; it.totalMs += ms }
            noteStreak(stealer)
        } else if (choice >= 0) {
            streaks[stealer] = 0
        }
        reveal(gained, picks, setOf(buzzer))
    }

    private fun reveal(gained: Map<String, Int>, picks: Map<String, Int>, alreadyApplied: Set<String> = emptySet()) {
        val q = current ?: return
        phase = Phase.REVEAL
        for ((id, points) in gained) if (id !in alreadyApplied) scores[id] = (scores[id] ?: 0) + points
        emit(PartyMsg("reveal", qid = qid, correct = q.correct, picks = picks, gained = gained, scores = scores.toMap(),
            streaks = streaks.toMap(), rope = if (settings.mode == PartyMode.TUG) rope else null))
        botReact(gained)
        qIndex++
        val token = nextToken()
        after(3.0) {
            if (phaseToken != token) return@after
            if (settings.mode == PartyMode.TUG &&
                (abs(rope) >= TUG_GOAL || tugAsked >= TUG_MAX_QUESTIONS || qIndex >= roundQuestions.size)
            ) finish() else nextQuestion()
        }
    }

    private fun endRound() {
        phase = Phase.ROUND_END
        emit(PartyMsg("roundEnd", round = round, scores = scores.toMap()))
        val token = nextToken()
        after(3.5) {
            if (phaseToken != token) return@after
            round++
            if (settings.mode == PartyMode.DUEL && round < duelRounds.size) {
                if (settings.draft) beginPick() else startRound("mixed")
            } else {
                finish()
            }
        }
    }

    // endregion

    // region Word Battle

    private fun startBattle() {
        phase = Phase.BATTLE
        val (rows, words) = PartyGrid.make(selectedThemes.flatMap { contentStore.words(it) }, 12)
        gridRows = rows
        gridWords = words
        claims.clear()
        emit(PartyMsg("battleStart", grid = rows, words = words, seconds = BATTLE_SECONDS, themeIds = settings.themeIds))
        val token = nextToken()
        after(BATTLE_SECONDS + 0.5) { if (phaseToken == token && phase == Phase.BATTLE) finish() }
        players.filter { it.isBot }.forEach { scheduleBotClaim(it, matchId) }
    }

    private fun claim(playerId: String, word: String, cells: List<Int>) {
        val upper = word.uppercase()
        if (upper !in gridWords || claims.containsKey(upper) || player(playerId) == null) return
        if (!PartyGrid.isStraightLine(cells)) return
        val spelled = PartyGrid.spell(cells, gridRows)
        if (spelled != upper && spelled.reversed() != upper) return
        claims[upper] = playerId
        scores[playerId] = (scores[playerId] ?: 0) + upper.length * 10
        stats[playerId]?.let { it.words++ }
        emit(PartyMsg("claimed", playerId = playerId, word = upper, cells = cells, scores = scores.toMap()))
        if (claims.size == gridWords.size) {
            val token = nextToken()
            after(1.2) { if (phaseToken == token) finish() }
        }
    }

    // endregion

    // region Finish

    private fun finish(reason: String? = null) {
        if (phase == Phase.OVER) return
        phase = Phase.OVER
        nextToken()
        for ((id, s) in scores) stats[id]?.points = s
        var winnerId: String? = null
        var winnerTeam: Int? = null
        var ropeOut: Int? = null
        when (settings.mode) {
            PartyMode.DUEL -> {
                val ranked = players.sortedByDescending { scores[it.id] ?: 0 }
                winnerId = when {
                    reason == "left" -> players.firstOrNull()?.id ?: ""
                    ranked.size >= 2 && scores[ranked[0].id] == scores[ranked[1].id] -> ""
                    else -> ranked.firstOrNull()?.id ?: ""
                }
            }
            PartyMode.TUG -> {
                ropeOut = rope
                winnerTeam = if (reason == "left") remainingTeam() else if (rope < 0) 0 else if (rope > 0) 1 else -1
            }
            PartyMode.BATTLE -> {
                val t0 = teamScore(0)
                val t1 = teamScore(1)
                winnerTeam = if (reason == "left") remainingTeam() else if (t0 > t1) 0 else if (t1 > t0) 1 else -1
            }
            PartyMode.RACE -> {
                // Highest score wins; "" = a tie at the top.
                val ranked = players.sortedByDescending { scores[it.id] ?: 0 }
                winnerId = if (ranked.size >= 2 && (scores[ranked[0].id] ?: 0) == (scores[ranked[1].id] ?: 0)) "" else ranked.firstOrNull()?.id ?: ""
            }
            PartyMode.CLASSIC -> Unit
        }
        emit(PartyMsg("matchEnd", scores = scores.toMap(), stats = stats.values.map { it.copy() }, reason = reason,
            winnerId = winnerId, winnerTeam = winnerTeam, rope = ropeOut))
    }

    private fun remainingTeam(): Int {
        val has0 = players.any { it.teamIndex == 0 }
        val has1 = players.any { it.teamIndex == 1 }
        return if (has0 && !has1) 0 else if (has1 && !has0) 1 else -1
    }

    private fun teamScore(team: Int) = players.filter { it.teamIndex == team }.sumOf { scores[it.id] ?: 0 }

    // endregion

    // region Bots

    private fun scheduleBots() {
        val q = current ?: return
        val currentQid = qid
        val plan = plan
        for (bot in players.filter { it.isBot }) {
            if (plan.kind == PartyRoundKind.STEAL) {
                if (Math.random() >= 0.55) continue
                after(2.5 + Math.random() * 4.5) { if (qid == currentQid && phase == Phase.BUZZ_OPEN) buzz(bot.id) }
            } else {
                val delay = 2.2 + Math.random() * (plan.seconds * 0.7 - 2.2)
                after(delay) {
                    if (qid == currentQid && phase == Phase.QUESTION) answer(bot.id, botChoice(q, skill(q)), (delay * 1000).toInt())
                }
            }
        }
    }

    private fun skill(q: LiveQuestion) = when (q.difficulty) {
        TriviaDifficulty.easy -> 0.8
        TriviaDifficulty.medium -> 0.65
        TriviaDifficulty.hard -> 0.5
    }

    private fun botChoice(q: LiveQuestion, skill: Double): Int =
        if (Math.random() < skill) q.correct else q.options.indices.filter { it != q.correct }.randomOrNull() ?: q.correct

    private fun scheduleBotClaim(bot: PartyPlayer, match: Int) {
        after(9 + Math.random() * 7) {
            if (matchId != match || phase != Phase.BATTLE) return@after
            val word = gridWords.filter { !claims.containsKey(it) }.randomOrNull()
            val cells = word?.let { PartyGrid.locate(it, gridRows) }
            if (word != null && cells != null) claim(bot.id, word, cells)
            scheduleBotClaim(bot, match)
        }
    }

    private fun botReact(gained: Map<String, Int>) {
        for (bot in players.filter { it.isBot }) {
            if (Math.random() >= 0.3) continue
            val tag = if ((gained[bot.id] ?: 0) > 0) listOf("fast", "gg").random() else listOf("close", "whoa", "nice").random()
            after(0.4 + Math.random() * 0.8) { emit(PartyMsg("reaction", playerId = bot.id, tag = tag)) }
        }
    }

    // endregion

    private fun player(id: String?) = players.firstOrNull { it.id == id }

    private fun nextToken(): Int = ++phaseToken

    private fun after(seconds: Double, work: () -> Unit) {
        val match = matchId
        handler.postDelayed({ if (matchId == match) work() }, (seconds * 1000).toLong())
    }
}
