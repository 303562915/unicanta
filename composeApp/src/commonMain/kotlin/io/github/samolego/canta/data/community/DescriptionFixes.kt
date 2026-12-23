package io.github.samolego.canta.data.community

import kotlinx.serialization.Serializable

/**
 * One proposed rewrite of an app's description, and how the community voted on it.
 *
 * The published line comes from the bloat list and is written for a build that may be two ROMs old;
 * this is the same line as the people who run the app would write it. A rewrite takes effect once
 * at least [needed] total votes have been cast and [shareNeeded] of them agree — e.g. 8 of 10 or
 * 16 of 20 — and the number on the page says which of the two is still missing.
 */
@Serializable
data class DescriptionFix(
    /** The rewrite's own id; 0 when the server did not send one. */
    val id: Long = 0L,
    /** The corrected description itself. */
    val body: String = "",
    /** Why it was corrected ("这条在 HyperOS 2 上叫…"); empty when the writer skipped it. */
    val note: String = "",
    /** The display name it was signed with. */
    val author: String = "",
    /** The identity number behind [author]: what "my rewrite" and one-per-identity are keyed on. */
    val authorId: String = "",
    val createdAt: String = "",
    /** Votes agreeing with this rewrite. */
    val agrees: Int = 0,
    /** Votes disagreeing with it. */
    val disagrees: Int = 0,
    /** How this install voted: true 认同, false 不认同, null while it did not vote. */
    val mine: Boolean? = null,
    /** True once the rewrite took effect: the app page shows [body] instead of the published line. */
    val applied: Boolean = false,
    /** Total votes needed before it can take effect; the backend's number, not a guess. */
    val needed: Int = VOTES_NEEDED,
    /** Share of all votes that has to agree; the backend's number, not a guess. */
    val shareNeeded: Float = SHARE_NEEDED,
) {
    val votes: Int get() = agrees + disagrees

    /** Share of the votes that agree, null while nobody voted. */
    val share: Float? get() = if (votes == 0) null else agrees.toFloat() / votes

    /** True when the total-vote and agree-share bars are both met. */
    val satisfied: Boolean get() = votes >= needed && (share ?: 0f) >= shareNeeded

    /** Total votes still missing, 0 once there are enough. */
    val missingVotes: Int get() = (needed - votes).coerceAtLeast(0)

    /** Voted again by this install? Then it can change its mind by tapping the other side. */
    val mineKnown: Boolean get() = mine != null

    companion object {
        /** Total votes a rewrite needs before it can replace the published description. */
        const val VOTES_NEEDED = 10

        /** Share of all votes that has to agree (8/10, 16/20); inclusive. */
        const val SHARE_NEEDED = 0.8f
    }
}

/** What the backend answered after one vote: the fresh counts and whether the rewrite now stands. */
data class DescriptionFixVote(
    val agrees: Int = 0,
    val disagrees: Int = 0,
    val applied: Boolean = false,
) {
    val votes: Int get() = agrees + disagrees
}
