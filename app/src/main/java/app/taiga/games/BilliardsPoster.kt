package app.taiga.games

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

enum class BilliardsPick(val label: String) {
    EIGHT("8-BALL"),
    NINE("9-BALL"),
    CUT("CUTTHROAT"),
    SNOOKER("SNOOKER"),
    ROTATION("ROTATION /61"),
    KILLER("KILLER"),
}

data class BilliardsLaunch(
    val mode: BilliardsPick,
    val opponents: List<String>,
    val online: Boolean,
    val tourney: Boolean,
    val useLag: Boolean = true,
)

private val TOURNEY_PICKS = setOf(BilliardsPick.EIGHT, BilliardsPick.NINE, BilliardsPick.SNOOKER, BilliardsPick.ROTATION)

/** Players needed, the picker included. 8-ball with four is 2 v 2. */
private fun fits(mode: BilliardsPick, count: Int, tourney: Boolean): Boolean = when {
    tourney -> count in 3..5
    mode == BilliardsPick.EIGHT -> count == 2 || count == 4
    mode == BilliardsPick.NINE || mode == BilliardsPick.SNOOKER -> count == 2
    else -> count in 2..5
}

@Composable
fun BilliardsPoster(
    who: String,
    onlineReady: Boolean,
    onLaunchOffline: (opponents: List<String>, mode: BilliardsPick, tourney: Boolean, useLag: Boolean) -> Unit,
    onLaunchOnline: (opponents: List<String>, mode: BilliardsPick, tourney: Boolean, useLag: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val others = remember(who) { EXTENDED_PLAYERS.filter { it != who } }
    var picked by remember(who) { mutableStateOf(setOf(others.first())) }
    var mode by remember { mutableStateOf(BilliardsPick.EIGHT) }
    var tourney by remember { mutableStateOf(false) }
    var useLag by remember { mutableStateOf(true) }

    val count = picked.size + 1
    val ok = fits(mode, count, tourney)
    val note = when {
        ok && mode == BilliardsPick.EIGHT && count == 4 && !tourney -> "Two against two."
        ok && useLag && !tourney -> "Lag for break first — closest to head rail breaks."
        ok && !onlineReady -> "Sign in on Home to play online."
        ok -> ""
        tourney -> "A tourney needs 3 to 5 players."
        mode == BilliardsPick.EIGHT -> "8-ball takes 2 players, or 4 for teams."
        else -> "${mode.label} takes 2 players."
    }

    SetupPoster(
        who = who,
        word = "BILLIARDS",
        players = others.map { p ->
            Choice(p, p in picked) {
                picked = if (p !in picked) picked + p else if (picked.size > 1) picked - p else picked
            }
        },
        modes = BilliardsPick.entries.map { m ->
            Choice(m.label, m == mode) {
                mode = m
                if (m !in TOURNEY_PICKS) tourney = false
            }
        },
        // Tourney is only offered for the modes that have one; Lag decides who breaks.
        settings = listOfNotNull(
            Choice("MATCH", !tourney) { tourney = false },
            if (mode in TOURNEY_PICKS) Choice("TOURNEY", tourney) { tourney = true } else null,
            if (!tourney) Choice("LAG", useLag) { useLag = true } else null,
            if (!tourney) Choice("NO LAG", !useLag) { useLag = false } else null,
        ),
        onBack = onBack,
        // Tourneys only exist online.
        offline = if (ok && !tourney) ({ onLaunchOffline(picked.toList(), mode, false, useLag) }) else null,
        online = if (ok && onlineReady) ({ onLaunchOnline(picked.toList(), mode, tourney, useLag) }) else null,
        browse = { onLaunchOnline(emptyList(), mode, false, false) },
        note = note,
    )
}
