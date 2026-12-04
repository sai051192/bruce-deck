package com.brucewifi.protocol

/**
 * The parallel-attack runner and its radio-role compatibility matrix — the core
 * logic of the app (BUILD_PLAN §7), ported verbatim from `canAdd()` in the mock.
 *
 * One radio ⇒ APSTA shares one channel: at most ONE `AP` feature plus any number
 * of `STA` features may run together; an `EXCL` feature runs only by itself, and
 * nothing may be added while an EXCL runs. Nothing can be armed while the link is
 * down. This is pure/Android-free so it unit-tests on a bare JDK.
 */

/** A live feature and its running counter, fed by `EVT` lines. [error] is set when
 *  the firmware reports the feature failed (e.g. netcut "target not in ARP range"). */
data class RunningAttack(
    val key: String,
    val sent: Long = 0,
    val startedAt: Long = 0,
    val error: String? = null,
)

/** The verdict for arming [Attack] `key`: either allowed, or blocked with the
 *  exact user-facing reason shown on the greyed tile / control screen. */
sealed interface CanAdd {
    val ok: Boolean
    val why: String?

    data object Ok : CanAdd {
        override val ok = true
        override val why: String? = null
    }
    data class Blocked(val reason: String) : CanAdd {
        override val ok = false
        override val why: String = reason
    }
}

/**
 * Immutable snapshot of what's running. `canAdd`/`start`/`stop`/`onEvt` return a
 * new snapshot, so ViewModels can expose it as `StateFlow` and tests can assert
 * transitions without mocking time or threads.
 */
data class Runner(
    val running: Map<String, RunningAttack> = emptyMap(),
    /** Features whose `wifi stop` is in flight: arming anything is blocked until the
     *  firmware's bounded (~3s) stop-join completes, so a new start can't race the
     *  still-exiting task (`ERR already running`). */
    val stopping: Set<String> = emptySet(),
) {
    val count: Int get() = running.size
    val isEmpty: Boolean get() = running.isEmpty()
    operator fun contains(key: String): Boolean = key in running

    private fun title(key: String): String = Catalog[key]?.title ?: key
    private fun role(key: String): RadioRole = Catalog.require(key).role

    /** Can [key] be armed right now, given [link]? Mirrors the mock's `canAdd`. */
    fun canAdd(key: String, link: LinkState): CanAdd {
        if (!link.isUp) return CanAdd.Blocked("link lost — reconnect first")
        if (key in running) return CanAdd.Blocked("already running")
        stopping.firstOrNull()?.let { return CanAdd.Blocked("stopping ${title(it)}…") }
        Catalog[key] ?: return CanAdd.Blocked("unknown feature")
        val keys = running.keys.toList()

        // While any EXCL feature runs, nothing new may be added.
        keys.firstOrNull { role(it) == RadioRole.EXCL }?.let {
            return CanAdd.Blocked("stop ${title(it)} (needs radio alone)")
        }
        return when (role(key)) {
            // EXCL needs an empty running set.
            RadioRole.EXCL -> if (keys.isEmpty()) CanAdd.Ok
                else CanAdd.Blocked("needs the radio alone — stop " + keys.joinToString(", ") { title(it) })
            // AP needs no existing AP (STA features may already run).
            RadioRole.AP -> keys.firstOrNull { role(it) == RadioRole.AP }
                ?.let { CanAdd.Blocked("${title(it)} already holds the AP") } ?: CanAdd.Ok
            // STA: allowed (no EXCL running, already checked).
            RadioRole.STA -> CanAdd.Ok
        }
    }

    /** Arm [key] (no-op if the rules forbid it). */
    fun start(key: String, link: LinkState, startedAt: Long = 0): Runner =
        if (canAdd(key, link).ok)
            copy(running = running + (key to RunningAttack(key, 0, startedAt)))
        else this

    /** Mark [key]'s stop as in flight (blocks arming until [stop] completes). */
    fun beginStop(key: String): Runner =
        if (key in running) copy(stopping = stopping + key) else this

    /** Stop one feature (clears any in-flight stop marker). */
    fun stop(key: String): Runner = copy(running = running - key, stopping = stopping - key)

    /** Halt everything (link lost). */
    fun stopAll(): Runner = Runner()

    /** Apply a counter update from an `EVT {feature,sent[,error]}` line. */
    fun onEvt(feature: String, sent: Long, error: String? = null): Runner {
        val cur = running[feature] ?: return this
        return copy(running = running + (feature to cur.copy(sent = sent, error = error)))
    }

    /** Bump a feature's counter by [delta] (when EVTs are deltas, not absolutes). */
    fun bump(feature: String, delta: Long): Runner {
        val cur = running[feature] ?: return this
        return copy(running = running + (feature to cur.copy(sent = cur.sent + delta)))
    }
}
