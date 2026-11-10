package com.mamatiquest.app.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Locks the party-mode wire format shared with iOS (`PartyModels.swift`).
 * The fixtures are what iOS's JSONEncoder writes; the encode checks guard the
 * one thing kotlinx does differently — it drops default values, and iOS
 * requires every PartyStat key.
 */
class PartyWireFormatTest {
    private val json = WireFormat.json

    @Test
    fun decodesIosPartyMessages() {
        val hello = json.decodeFromString(MultiplayerMessage.serializer(),
            """{"player":{"id":"a","name":"Ann"},"type":"hello","v":2}""")
        assertEquals(MultiplayerMessage.Hello(PlayerInfo("a", "Ann"), 2), hello)

        val room = json.decodeFromString(MultiplayerMessage.serializer(),
            """{"party":{"draft":true,"mode":"tug","players":[{"id":"a","name":"Ann","team":0},{"bot":true,"id":"bot-1","name":"Quizbot","team":1}],"themeIds":["animals","music"],"type":"room"},"type":"party"}""")
        val msg = (room as MultiplayerMessage.Party).party
        assertEquals(PartyMode.TUG, msg.mode)
        assertEquals(listOf("animals", "music"), msg.themeIds)
        assertTrue(msg.players!![1].isBot)

        val end = json.decodeFromString(MultiplayerMessage.serializer(),
            """{"party":{"scores":{"a":300},"stats":[{"answered":3,"bestStreak":2,"correct":2,"playerId":"a","points":300,"steals":0,"totalMs":5000,"words":0}],"type":"matchEnd","winnerId":"a"},"type":"party"}""")
        assertEquals(2, (end as MultiplayerMessage.Party).party.stats!![0].correct)
    }

    @Test
    fun encodesEveryStatKeyForIos() {
        val line = json.encodeToString(MultiplayerMessage.serializer(),
            MultiplayerMessage.Party(PartyMsg("matchEnd", scores = mapOf("a" to 0), stats = listOf(PartyStat.empty("a")), winnerTeam = -1)))
        for (key in listOf("correct", "answered", "totalMs", "bestStreak", "steals", "words", "points")) {
            assertTrue("missing $key in $line", line.contains("\"$key\":0"))
        }
        assertTrue(!line.contains("null"))
    }

    /** Writes Android-encoded host messages for the iOS decode check (build/party-fixtures.jsonl). */
    @Test
    fun writeFixturesForIos() {
        val msgs = listOf(
            MultiplayerMessage.Hello(PlayerInfo("b", "Pixel"), PARTY_VERSION),
            MultiplayerMessage.Party(PartyMsg("room", players = listOf(PartyPlayer("a", "Ann", 0), PartyPlayer("bot-1", "Quizbot", 1, true)), mode = PartyMode.DUEL, themeIds = emptyList(), draft = true)),
            MultiplayerMessage.Party(PartyMsg("pickStart", round = 0, roundKind = "speed", chooserId = "b", themeIds = listOf("animals", "mixed"), seconds = 10)),
            MultiplayerMessage.Party(PartyMsg("question", qid = 1, round = 0, roundKind = "steal", index = 0, count = 4, text = "Q?", options = listOf("1", "2"), seconds = 10, multiplier = 1, themeId = "mixed")),
            MultiplayerMessage.Party(PartyMsg("reveal", qid = 1, correct = 0, picks = mapOf("a" to 0), gained = mapOf("a" to 200), scores = mapOf("a" to 200, "b" to -50), streaks = mapOf("a" to 1), rope = 6)),
            MultiplayerMessage.Party(PartyMsg("battleStart", grid = List(10) { "ABCDEFGHIJ" }, words = listOf("ABC"), seconds = 150, themeIds = emptyList())),
            MultiplayerMessage.Party(PartyMsg("claimed", playerId = "a", word = "ABC", cells = listOf(0, 1, 2), scores = mapOf("a" to 30))),
            MultiplayerMessage.Party(PartyMsg("matchEnd", scores = mapOf("a" to 0), stats = listOf(PartyStat.empty("a")), winnerId = "", winnerTeam = -1, rope = 0)),
        )
        File("build/party-fixtures.jsonl").writeText(msgs.joinToString("\n") { json.encodeToString(MultiplayerMessage.serializer(), it) })
    }
}
