package com.mamatiquest.app.viewmodels

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mamatiquest.app.data.ContentStore
import com.mamatiquest.app.data.LevelCatalog
import com.mamatiquest.app.models.GameTheme
import com.mamatiquest.app.models.MultiplayerMessage
import com.mamatiquest.app.models.NetworkQuestion
import com.mamatiquest.app.models.PARTY_VERSION
import com.mamatiquest.app.models.PartyMode
import com.mamatiquest.app.models.PartyMsg
import com.mamatiquest.app.models.PartyPlayer
import com.mamatiquest.app.models.PartyRacers
import com.mamatiquest.app.models.PartyReactions
import com.mamatiquest.app.models.PartyRoundKind
import com.mamatiquest.app.models.PartyTeams
import com.mamatiquest.app.models.PlayerInfo
import com.mamatiquest.app.models.PlayerScore
import com.mamatiquest.app.models.TriviaQuestion
import com.mamatiquest.app.services.GameServicesReporter
import com.mamatiquest.app.services.LocalMultiplayerService
import com.mamatiquest.app.services.PartyHost
import com.mamatiquest.app.services.PlayGamesReporter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

enum class MultiplayerRole { UNDECIDED, HOST, CLIENT }
enum class MultiplayerPhase { ROLE_SELECT, BROWSING, LOBBY, PLAYING, RESULTS }

/**
 * Android counterpart to iOS's `MultiplayerViewModel` — same host-authoritative
 * wire protocol and scoring rules, running over [LocalMultiplayerService]
 * (Bonjour discovery + TCP on the local network), which iOS speaks too.
 */
class MultiplayerViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("wq_player", Context.MODE_PRIVATE)
    private val contentStore = ContentStore.getInstance(application)
    private val gameServices: GameServicesReporter = PlayGamesReporter

    val myId: String = prefs.getString(KEY_PLAYER_ID, null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString(KEY_PLAYER_ID, it).apply()
    }

    var phase by mutableStateOf(MultiplayerPhase.ROLE_SELECT)
        private set
    var role by mutableStateOf(MultiplayerRole.UNDECIDED)
        private set

    // Android has no direct "device name" API without extra permissions/APIs;
    // Build.MODEL is the closest lightweight analogue to iOS's UIDevice.current.name.
    var playerName by mutableStateOf(prefs.getString(KEY_PLAYER_NAME, null) ?: Build.MODEL ?: "Player")
        private set

    var players by mutableStateOf<List<PlayerInfo>>(emptyList())
        private set
    var discoveredHosts by mutableStateOf<List<LocalMultiplayerService.DiscoveredHost>>(emptyList())
        private set
    var connectingToHostId by mutableStateOf<String?>(null)
    /** Guest only: why the session ended under us (host left, game already running). */
    var sessionEndedMessage by mutableStateOf<String?>(null)

    /** Theme ids picked in the room; empty = Mixed (all themes); several = a multi-theme game. */
    var selectedThemeIds by mutableStateOf<List<String>>(emptyList())
        private set
    var questionCount by mutableIntStateOf(8)

    // Party modes (Duel, Tug of War, Word Battle) — see PartyHost / PartyModels.
    var mode by mutableStateOf(PartyMode.CLASSIC)
        private set
    var draft by mutableStateOf(true)
        private set
    var partyPlayers by mutableStateOf<List<PartyPlayer>>(emptyList())
        private set
    var party by mutableStateOf(PartyState())
        private set
    private var partyHost: PartyHost? = null
    /** hello `v` per player id; missing = an older WordQuest (Classic only). */
    private val versions = mutableMapOf<String, Int>()

    var questions by mutableStateOf<List<NetworkQuestion>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var timePerQuestion by mutableIntStateOf(15)
        private set
    var timeRemaining by mutableIntStateOf(15)
        private set
    var selectedAnswer by mutableStateOf<Int?>(null)
        private set
    var hasAnswered by mutableStateOf(false)
        private set
    var revealedCorrectIndex by mutableStateOf<Int?>(null)
        private set
    var scores by mutableStateOf<List<PlayerScore>>(emptyList())
        private set
    var themeForGame by mutableStateOf<GameTheme?>(null)
        private set

    private var service: LocalMultiplayerService? = null
    private var fullQuestions: List<TriviaQuestion> = emptyList()
    private val answersThisQuestion = mutableMapOf<String, Pair<Int, Int>>()
    private var questionStartedAtMs = 0L
    private var timerJob: Job? = null
    private val cumulativeScores = mutableMapOf<String, PlayerScore>()
    private val endpointIdToPlayerId = mutableMapOf<String, String>()
    private var isResolvingQuestion = false
    /** Bumped by leaveGame() so a pending "next question" step from the game just left can't run. */
    private var gameGeneration = 0

    fun updatePlayerName(name: String) {
        playerName = name // exactly as typed, so spaces and an empty field work while editing
        prefs.edit().putString(KEY_PLAYER_NAME, publicName).apply()
    }

    /** What other players see. */
    private val publicName: String get() = playerName.trim().ifEmpty { "Player" }

    private fun setupService() {
        val s = LocalMultiplayerService(getApplication(), "$publicName#${myId.take(4)}")
        s.onPeerConnected = { endpointId -> handlePeerConnected(endpointId) }
        s.onPeerDisconnected = { endpointId -> handlePeerDisconnected(endpointId) }
        s.onReceive = { message, endpointId -> handleMessage(message, endpointId) }
        service = s
    }

    // region Host

    fun startHosting() {
        role = MultiplayerRole.HOST
        setupService()
        service?.startHosting()
        players = listOf(PlayerInfo(myId, publicName))
        partyHost = PartyHost(myId, publicName, contentStore) { msg ->
            service?.send(MultiplayerMessage.Party(msg))
            applyParty(msg)
        }.also { host -> host.update { it.copy(themeIds = selectedThemeIds) } }
        phase = MultiplayerPhase.LOBBY
    }

    fun startGame() {
        val svc = service ?: return
        if (role != MultiplayerRole.HOST) return
        if (mode != PartyMode.CLASSIC) {
            val host = partyHost ?: return
            if (startProblem != null) return
            host.sync(players)
            host.start()
            return
        }
        val theme = classicTheme
        val qs = LevelCatalog.randomQuestions(contentStore, selectedThemeIds, questionCount)
        if (qs.isEmpty()) return
        fullQuestions = qs
        themeForGame = theme
        questions = qs.map { NetworkQuestion(it.text, it.options) }
        timePerQuestion = 15
        scores = emptyList() // a rematch starts from zero, not from last game's scoreboard
        cumulativeScores.clear()
        players.forEach { cumulativeScores[it.id] = PlayerScore(it.id, it.name, 0, 0) }

        svc.send(MultiplayerMessage.GameStart(questions, timePerQuestion, theme))
        phase = MultiplayerPhase.PLAYING
        beginQuestion(0)
    }

    private fun beginQuestion(index: Int) {
        isResolvingQuestion = false
        currentIndex = index
        selectedAnswer = null
        hasAnswered = false
        revealedCorrectIndex = null
        answersThisQuestion.clear()
        questionStartedAtMs = System.currentTimeMillis()
        timeRemaining = timePerQuestion
        service?.send(MultiplayerMessage.QuestionStart(index))
        startLocalTimer()
    }

    private fun startLocalTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                if (timeRemaining > 0) timeRemaining--
                // Resolve on the tick that reaches 0; waiting one more tick made every question last 16 s.
                if (timeRemaining <= 0) {
                    if (role == MultiplayerRole.HOST) finishQuestion()
                    return@launch
                }
            }
        }
    }

    private fun finishQuestion() {
        if (role != MultiplayerRole.HOST || currentIndex >= fullQuestions.size) return
        if (isResolvingQuestion) return
        isResolvingQuestion = true
        timerJob?.cancel()
        val correctIndex = fullQuestions[currentIndex].correctIndex
        val points = fullQuestions[currentIndex].difficulty.points

        for (player in players) {
            val current = cumulativeScores[player.id] ?: continue
            val answer = answersThisQuestion[player.id]
            cumulativeScores[player.id] = if (answer != null && answer.first == correctIndex) {
                val remainingMs = maxOf(0, timePerQuestion * 1000 - answer.second)
                current.copy(score = current.score + points + (remainingMs / 1000) * 5, correctCount = current.correctCount + 1)
            } else {
                current
            }
        }

        val scoresArray = cumulativeScores.values.sortedByDescending { it.score }
        scores = scoresArray
        revealedCorrectIndex = correctIndex
        service?.send(MultiplayerMessage.QuestionResult(currentIndex, correctIndex, scoresArray))

        val generation = gameGeneration
        viewModelScope.launch {
            delay(3000)
            if (generation != gameGeneration || role != MultiplayerRole.HOST) return@launch
            val next = currentIndex + 1
            if (next >= fullQuestions.size) {
                service?.send(MultiplayerMessage.GameOver(scoresArray))
                phase = MultiplayerPhase.RESULTS
                checkChampionAchievement(scoresArray)
            } else {
                beginQuestion(next)
            }
        }
    }

    private fun hostReceivedAnswer(playerId: String, questionIndex: Int, answerIndex: Int) {
        if (role != MultiplayerRole.HOST || questionIndex != currentIndex) return
        val question = fullQuestions.getOrNull(currentIndex) ?: return
        if (players.none { it.id == playerId }) return
        if (answersThisQuestion.containsKey(playerId)) return // first answer counts; no changing it
        if (answerIndex !in question.options.indices) return
        // Elapsed time is derived from the host's own receipt clock rather than trusting
        // the peer-reported value, since a modified client could otherwise always claim
        // elapsedMs = 0 for the maximum speed bonus every question.
        val elapsedMs = (System.currentTimeMillis() - questionStartedAtMs).toInt().coerceIn(0, timePerQuestion * 1000)
        answersThisQuestion[playerId] = answerIndex to elapsedMs
        finishIfEveryoneAnswered()
    }

    /**
     * Checks the players still here, not the number of answers: someone who answered
     * and then left must not count for a player who is still thinking.
     */
    private fun finishIfEveryoneAnswered() {
        if (players.all { answersThisQuestion.containsKey(it.id) }) finishQuestion()
    }

    // endregion

    // region Client

    fun startBrowsing() {
        role = MultiplayerRole.CLIENT
        setupService()
        service?.startDiscovery()
        phase = MultiplayerPhase.BROWSING
        viewModelScope.launch {
            service?.discoveredHosts?.collect { discoveredHosts = it }
        }
    }

    /** Debug-only test hook: join a host by address instead of discovery. */
    fun debugJoinAddress(address: String, port: Int) {
        role = MultiplayerRole.CLIENT
        setupService()
        phase = MultiplayerPhase.BROWSING
        service?.debugConnect(address, port)
    }

    fun joinHost(host: LocalMultiplayerService.DiscoveredHost) {
        connectingToHostId = host.endpointId
        service?.requestConnection(host.endpointId)
    }

    // endregion

    // region Shared

    fun selectAnswer(index: Int) {
        if (hasAnswered) return
        hasAnswered = true
        selectedAnswer = index
        if (role == MultiplayerRole.HOST) {
            hostReceivedAnswer(myId, currentIndex, index)
        } else {
            val elapsedMs = (System.currentTimeMillis() - questionStartedAtMs).toInt()
            service?.send(MultiplayerMessage.Answer(myId, currentIndex, index, elapsedMs))
        }
    }

    private fun handlePeerConnected(endpointId: String) {
        service?.send(MultiplayerMessage.Hello(PlayerInfo(myId, publicName), PARTY_VERSION), to = listOf(endpointId))
        // Not mid-game: a lobbyState would pull a late joiner into the room before their hello is turned away.
        if (role == MultiplayerRole.HOST && phase != MultiplayerPhase.PLAYING) broadcastLobby()
    }

    private fun handlePeerDisconnected(endpointId: String) {
        if (role == MultiplayerRole.CLIENT) {
            // A guest's only connection is the host's.
            connectingToHostId = null
            if (sessionEndedMessage == null) {
                if (phase == MultiplayerPhase.LOBBY || phase == MultiplayerPhase.PLAYING) {
                    sessionEndedMessage = "The host left the game."
                } else if (phase == MultiplayerPhase.BROWSING && endpointIdToPlayerId.containsKey(endpointId)) {
                    sessionEndedMessage = "Lost the connection to the host."
                }
            }
            endpointIdToPlayerId.remove(endpointId)
            return
        }
        val id = endpointIdToPlayerId.remove(endpointId) ?: return
        // The same player may already be back on a new connection (rejoined before the old
        // socket timed out); keep them in that case.
        if (endpointIdToPlayerId.containsValue(id)) return
        players = players.filterNot { it.id == id }
        if (role == MultiplayerRole.HOST) {
            partyHost?.remove(id)
            broadcastLobby()
            // If they were the only one left to answer, don't wait out the clock.
            if (mode == PartyMode.CLASSIC && phase == MultiplayerPhase.PLAYING) finishIfEveryoneAnswered()
        }
    }

    private fun broadcastLobby() {
        service?.send(MultiplayerMessage.LobbyState(players, myId, questionCount))
    }

    private fun handleMessage(message: MultiplayerMessage, endpointId: String) {
        when (message) {
            is MultiplayerMessage.Hello -> {
                if (role == MultiplayerRole.HOST && phase == MultiplayerPhase.PLAYING && players.none { it.id == message.player.id }) {
                    // Mid-game joiners never get the questions and stall every round; turn them
                    // away (playerLeft with their own id tells them why).
                    val svc = service
                    svc?.send(MultiplayerMessage.PlayerLeft(message.player.id), to = listOf(endpointId))
                    viewModelScope.launch { delay(500); svc?.disconnect(endpointId) }
                    return
                }
                endpointIdToPlayerId[endpointId] = message.player.id
                versions[message.player.id] = message.v ?: 1
                if (role == MultiplayerRole.HOST && players.none { it.id == message.player.id }) {
                    players = players + message.player
                    // Defensive: if this Hello arrives after startGame() already snapshotted
                    // cumulativeScores, seed an entry so a mid-game (re)join isn't silently unscored.
                    cumulativeScores.putIfAbsent(message.player.id, PlayerScore(message.player.id, message.player.name, 0, 0))
                    broadcastLobby()
                }
                if (role == MultiplayerRole.HOST && partyHost?.isInLobby == true) partyHost?.sync(players)
            }
            is MultiplayerMessage.LobbyState -> {
                if (role != MultiplayerRole.CLIENT) return
                players = message.players
                questionCount = message.questionCount
                // Only the first lobbyState moves a guest into the room; later ones
                // (sent whenever someone joins) must not pull them out of a game.
                if (phase == MultiplayerPhase.BROWSING || phase == MultiplayerPhase.ROLE_SELECT) phase = MultiplayerPhase.LOBBY
            }
            is MultiplayerMessage.GameStart -> {
                questions = message.questions
                timePerQuestion = message.timePerQuestion
                themeForGame = message.theme
                scores = emptyList()
                phase = MultiplayerPhase.PLAYING
            }
            is MultiplayerMessage.QuestionStart -> {
                currentIndex = message.index
                selectedAnswer = null
                hasAnswered = false
                revealedCorrectIndex = null
                questionStartedAtMs = System.currentTimeMillis()
                timeRemaining = timePerQuestion
                startLocalTimer()
            }
            is MultiplayerMessage.Answer -> {
                // Score the player this connection said hello as, not the id in the message.
                val id = endpointIdToPlayerId[endpointId] ?: return
                hostReceivedAnswer(id, message.questionIndex, message.answerIndex)
            }
            is MultiplayerMessage.QuestionResult -> {
                if (message.index != currentIndex) return
                revealedCorrectIndex = message.correctIndex
                scores = message.scores
            }
            is MultiplayerMessage.GameOver -> {
                scores = message.scores
                phase = MultiplayerPhase.RESULTS
                checkChampionAchievement(message.scores)
            }
            is MultiplayerMessage.PlayerLeft -> {
                if (role == MultiplayerRole.CLIENT && message.playerId == myId &&
                    (phase == MultiplayerPhase.BROWSING || phase == MultiplayerPhase.LOBBY)
                ) {
                    sessionEndedMessage = "That game has already started. Try again when it's back in the room."
                    return
                }
                players = players.filterNot { it.id == message.playerId }
            }
            is MultiplayerMessage.Party -> {
                if (role == MultiplayerRole.HOST) {
                    val id = endpointIdToPlayerId[endpointId] ?: return
                    partyHost?.handle(message.party, id)
                } else {
                    applyParty(message.party)
                }
            }
        }
    }

    private fun checkChampionAchievement(finalScores: List<PlayerScore>) {
        if (finalScores.size > 1 && finalScores.first().id == myId) {
            gameServices.reportAchievement(GameServicesReporter.AchievementId.MULTIPLAYER_CHAMPION)
        }
    }

    val isHost: Boolean get() = role == MultiplayerRole.HOST
    val myScore: PlayerScore? get() = scores.firstOrNull { it.id == myId }
    val myRank: Int? get() = scores.indexOfFirst { it.id == myId }.takeIf { it >= 0 }?.plus(1)
    val currentQuestion: NetworkQuestion? get() = questions.getOrNull(currentIndex)
    val totalQuestions: Int get() = questions.size
    val connectedCount: Int get() = players.size

    fun leaveGame() {
        timerJob?.cancel()
        partyHost?.stop()
        partyHost = null
        party = PartyState()
        partyPlayers = emptyList()
        versions.clear()
        mode = PartyMode.CLASSIC
        service?.disconnect()
        service = null
        phase = MultiplayerPhase.ROLE_SELECT
        role = MultiplayerRole.UNDECIDED
        players = emptyList()
        scores = emptyList()
        questions = emptyList()
        discoveredHosts = emptyList()
        endpointIdToPlayerId.clear()
        answersThisQuestion.clear()
        cumulativeScores.clear()
        isResolvingQuestion = false
        gameGeneration++
        fullQuestions = emptyList()
        currentIndex = 0
        connectingToHostId = null
    }

    // region Party modes

    fun theme(id: String?): GameTheme = if (id == null || id == "mixed") MIXED_THEME else contentStore.theme(id)

    /** Theme shown for a Classic game: the one picked, or "Mixed" for several/all. */
    val classicTheme: GameTheme get() = if (selectedThemeIds.size == 1) theme(selectedThemeIds[0]) else MIXED_THEME

    fun partyPlayer(id: String?) = partyPlayers.firstOrNull { it.id == id }
    val myTeam: Int get() = partyPlayer(myId)?.teamIndex ?: 0
    /** Highlight colour for a player's words: their team's (Battle) or their own by seat (Race). */
    fun claimColorHex(playerId: String?): String =
        if (mode == PartyMode.RACE) {
            val seat = partyPlayers.indexOfFirst { it.id == playerId }.coerceAtLeast(0)
            PartyRacers.colors[seat % PartyRacers.colors.size]
        } else PartyTeams.colors[if (partyPlayer(playerId)?.teamIndex == 1) 1 else 0]
    fun teamScore(team: Int) = partyPlayers.filter { it.teamIndex == team }.sumOf { party.scores[it.id] ?: 0 }
    fun versionOf(id: String): Int? = versions[id]

    val outdatedPlayers: List<String>
        get() = players.filter { it.id != myId && (versions[it.id] ?: 1) < mode.minVersion }.map { it.name }

    val startProblem: String?
        get() = if (!isHost || mode == PartyMode.CLASSIC) null else partyHost?.startProblem(outdatedPlayers)

    fun setPartyMode(newMode: PartyMode) { if (isHost) partyHost?.update { it.copy(mode = newMode) } }
    fun setDraftEnabled(on: Boolean) { if (isHost) partyHost?.update { it.copy(draft = on) } }

    fun toggleTheme(id: String?) {
        val all = contentStore.themes.map { it.id }
        var ids = selectedThemeIds.toMutableList()
        if (id == null) ids.clear() else if (!ids.remove(id)) ids.add(id)
        if (ids.size == all.size) ids.clear()
        val sorted = all.filter { it in ids }
        selectedThemeIds = sorted
        partyHost?.update { it.copy(themeIds = sorted) }
    }

    fun isThemeSelected(id: String?) = if (id == null) selectedThemeIds.isEmpty() else id in selectedThemeIds

    fun addBot() = partyHost?.addBot()
    fun removeBot(id: String) = partyHost?.removeBot(id)
    fun moveToTeam(id: String, team: Int) = partyHost?.setTeam(id, team)

    private fun sendParty(msg: PartyMsg) {
        if (isHost) partyHost?.handle(msg, myId) else service?.send(MultiplayerMessage.Party(msg))
    }

    fun setMyTeam(team: Int) {
        if (isHost) moveToTeam(myId, team) else sendParty(PartyMsg("setTeam", team = team))
    }

    fun partyAnswer(choice: Int) {
        val q = party.question ?: return
        if (party.stage != PartyState.Stage.QUESTION || q.myChoice != null) return
        if (q.kind == PartyRoundKind.STEAL) {
            val mine = (q.buzzerId == myId && q.stealerId == null) || q.stealerId == myId
            if (!mine || choice in q.disabled) return
        }
        party = party.copy(question = q.copy(myChoice = choice))
        sendParty(PartyMsg("answer", qid = q.qid, choice = choice))
    }

    fun partyBuzz() {
        val q = party.question ?: return
        if (party.stage != PartyState.Stage.QUESTION || q.kind != PartyRoundKind.STEAL || q.buzzerId != null) return
        sendParty(PartyMsg("buzz", qid = q.qid))
    }

    fun partyPick(themeId: String) {
        if (party.stage == PartyState.Stage.PICK && party.pick?.chooserId == myId) sendParty(PartyMsg("pick", themeId = themeId))
    }

    fun partyClaim(word: String, cells: List<Int>) = sendParty(PartyMsg("claim", word = word, cells = cells))
    fun partyReact(tag: String) = sendParty(PartyMsg("reaction", tag = tag))

    /** Host: return everyone from the results screen to the room to change mode/teams. */
    fun backToRoom() {
        val host = partyHost ?: return
        if (!isHost) return
        host.stop()
        phase = MultiplayerPhase.LOBBY
        broadcastLobby()
        host.sync(players)
        host.broadcastRoom(reason = "lobby")
    }

    private fun applyParty(msg: PartyMsg) {
        val now = System.currentTimeMillis()
        when (msg.type) {
            "room" -> {
                msg.players?.let { partyPlayers = it }
                mode = msg.mode ?: PartyMode.CLASSIC
                draft = msg.draft ?: true
                selectedThemeIds = msg.themeIds ?: emptyList()
                if (!isHost && phase == MultiplayerPhase.RESULTS && msg.reason == "lobby") phase = MultiplayerPhase.LOBBY
            }
            "pickStart" -> {
                beginPartyMatchIfNeeded()
                party = party.copy(pick = msg, pickEndsMs = now + (msg.seconds ?: 10) * 1000L, stage = PartyState.Stage.PICK)
            }
            "roundStart" -> {
                beginPartyMatchIfNeeded()
                party = party.copy(roundInfo = msg, stage = PartyState.Stage.ROUND_INTRO)
            }
            "question" -> {
                beginPartyMatchIfNeeded()
                party = party.copy(
                    question = PartyState.Question(
                        qid = msg.qid ?: 0, text = msg.text ?: "", options = msg.options ?: emptyList(),
                        seconds = msg.seconds ?: 10, multiplier = msg.multiplier ?: 1, kind = PartyRoundKind.of(msg.roundKind),
                        index = msg.index ?: 0, count = msg.count ?: 0, themeId = msg.themeId ?: "mixed",
                    ),
                    reveal = null, stage = PartyState.Stage.QUESTION,
                )
            }
            "lockedIn" -> {
                val q = party.question ?: return
                val id = msg.playerId ?: return
                if (q.qid == msg.qid) party = party.copy(question = q.copy(locked = q.locked + id))
            }
            "buzzed" -> {
                val q = party.question ?: return
                if (q.qid == msg.qid) party = party.copy(question = q.copy(buzzerId = msg.playerId, buzzEndsMs = now + (msg.seconds ?: 6) * 1000L))
            }
            "stealOpen" -> {
                val q = party.question ?: return
                if (q.qid != msg.qid) return
                party = party.copy(
                    question = q.copy(stealerId = msg.playerId, disabled = msg.disabled ?: emptyList(),
                        stealEndsMs = now + (msg.seconds ?: 6) * 1000L, myChoice = if (msg.playerId == myId) null else q.myChoice),
                    scores = msg.scores ?: party.scores,
                )
            }
            "reveal" -> {
                if (party.question?.qid != msg.qid) return
                party = party.copy(reveal = msg, stage = PartyState.Stage.REVEAL, scores = msg.scores ?: party.scores,
                    streaks = msg.streaks ?: party.streaks, rope = msg.rope ?: party.rope)
            }
            "roundEnd" -> party = party.copy(scores = msg.scores ?: party.scores, stage = PartyState.Stage.ROUND_END)
            "battleStart" -> {
                beginPartyMatchIfNeeded(force = true)
                party = party.copy(battle = PartyState.Battle(msg.grid ?: emptyList(), msg.words ?: emptyList(), now + (msg.seconds ?: 150) * 1000L),
                    stage = PartyState.Stage.BATTLE)
            }
            "claimed" -> {
                val word = msg.word ?: return
                val id = msg.playerId ?: return
                val b = party.battle ?: return
                party = party.copy(battle = b.copy(claims = b.claims + (word to PartyState.Claim(id, msg.cells ?: emptyList()))),
                    scores = msg.scores ?: party.scores)
            }
            "matchEnd" -> {
                party = party.copy(scores = msg.scores ?: party.scores, rope = msg.rope ?: party.rope, result = msg)
                finishPartyMatch(msg)
            }
            "reaction" -> {
                val id = msg.playerId ?: return
                floatText(id, PartyReactions.label(msg.tag ?: return))
            }
            "playerLeft" -> {
                val id = msg.playerId ?: return
                partyPlayer(id)?.let { floatText(id, "${it.name} left") }
                partyPlayers = partyPlayers.filterNot { it.id == id }
            }
        }
    }

    private fun beginPartyMatchIfNeeded(force: Boolean = false) {
        if (phase == MultiplayerPhase.PLAYING && !force) return
        party = PartyState(scores = partyPlayers.associate { it.id to 0 })
        phase = MultiplayerPhase.PLAYING
    }

    private fun floatText(playerId: String, text: String) {
        val item = PartyState.Floating(playerId = playerId, text = text)
        party = party.copy(floating = party.floating + item)
        viewModelScope.launch {
            delay(2400)
            party = party.copy(floating = party.floating.filterNot { it.id == item.id })
        }
    }

    /** Converts the party result into the classic scores list so the existing results screen works unchanged. */
    private fun finishPartyMatch(msg: PartyMsg) {
        val stats = (msg.stats ?: emptyList()).associateBy { it.playerId }
        scores = partyPlayers.map { p ->
            PlayerScore(p.id, p.name, party.scores[p.id] ?: 0,
                stats[p.id]?.let { if (mode.isWordSearch) it.words else it.correct } ?: 0)
        }.sortedByDescending { it.score }
        phase = MultiplayerPhase.RESULTS
        val iWon = if (mode == PartyMode.DUEL || mode == PartyMode.RACE) msg.winnerId == myId else (msg.winnerTeam ?: -1) == myTeam
        if (iWon && partyPlayers.any { !it.isBot && it.id != myId }) {
            gameServices.reportAchievement(GameServicesReporter.AchievementId.MULTIPLAYER_CHAMPION)
        }
    }

    // endregion

    override fun onCleared() {
        super.onCleared()
        partyHost?.stop()
        timerJob?.cancel()
        service?.disconnect()
    }

    companion object {
        private const val KEY_PLAYER_ID = "wq.player.id"
        private const val KEY_PLAYER_NAME = "wq.player.name"
        val MIXED_THEME = GameTheme(id = "mixed", name = "Mixed", icon = "sparkles", colorPrimary = "#7209B7", colorSecondary = "#EF476F")
    }
}
