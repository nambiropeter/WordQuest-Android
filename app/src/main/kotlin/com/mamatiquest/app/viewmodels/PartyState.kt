package com.mamatiquest.app.viewmodels

import com.mamatiquest.app.models.PartyMsg
import com.mamatiquest.app.models.PartyRoundKind
import java.util.UUID

/** Client-side state for the party modes, built from the host's PartyMsg stream (mirrors iOS PartyState). */
data class PartyState(
    val stage: Stage = Stage.PICK,
    val pick: PartyMsg? = null,
    val pickEndsMs: Long = 0,
    val roundInfo: PartyMsg? = null,
    val question: Question? = null,
    val reveal: PartyMsg? = null,
    val scores: Map<String, Int> = emptyMap(),
    val streaks: Map<String, Int> = emptyMap(),
    val rope: Int = 0,
    val battle: Battle? = null,
    val result: PartyMsg? = null,
    val floating: List<Floating> = emptyList(),
) {
    enum class Stage { PICK, ROUND_INTRO, QUESTION, REVEAL, ROUND_END, BATTLE }

    data class Question(
        val qid: Int,
        val text: String,
        val options: List<String>,
        val seconds: Int,
        val multiplier: Int,
        val kind: PartyRoundKind,
        val index: Int,
        val count: Int,
        val themeId: String,
        val startedAtMs: Long = System.currentTimeMillis(),
        val myChoice: Int? = null,
        val locked: Set<String> = emptySet(),
        val buzzerId: String? = null,
        val buzzEndsMs: Long? = null,
        val stealerId: String? = null,
        val stealEndsMs: Long? = null,
        val disabled: List<Int> = emptyList(),
    )

    data class Claim(val playerId: String, val cells: List<Int>)
    data class Battle(val rows: List<String>, val words: List<String>, val endsAtMs: Long, val claims: Map<String, Claim> = emptyMap())
    data class Floating(val id: String = UUID.randomUUID().toString(), val playerId: String, val text: String)
}
