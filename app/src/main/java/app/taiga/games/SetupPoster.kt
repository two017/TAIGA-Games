package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One item in a list. Selected is black, available is white. */
class Choice(val label: String, val selected: Boolean, val onPick: () -> Unit)

class SetupRoom(val text: String, val action: String, val onOpen: () -> Unit)

private val ROW = 38.dp

/**
 * The one setup screen, read as a sentence: "Aryan K versus … in a … match".
 * It never scrolls; everything scales down together on short screens.
 * [settings] hang off the selected mode, [levels] off the selected player.
 * A null [offline] or [online] hides that arrow.
 */
@Composable
fun SetupPoster(
    who: String,
    word: String,
    players: List<Choice>,
    modes: List<Choice>,
    settings: List<Choice>,
    onBack: () -> Unit,
    offline: (() -> Unit)?,
    online: (() -> Unit)?,
    levels: List<Choice> = emptyList(),
    note: String = "",
    rooms: List<SetupRoom> = emptyList(),
    browse: (() -> Unit)? = null,
) {
    var browsing by remember { mutableStateOf(false) }
    // Without match or tourney to choose, the sentence is just "in classic".
    val article = when {
        settings.isEmpty() -> "in"
        modes.firstOrNull { it.selected }?.label?.startsWith("8") == true -> "in an"
        else -> "in a"
    }
    val density = LocalDensity.current

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Brand.Orange).statusBarsPadding().navigationBarsPadding(),
    ) {
        // Height of everything at full size, in dp.
        val need = 370f + 38f * (players.size + modes.size)
        val k = minOf(1f, maxHeight.value / need, maxWidth.value / 390f)
        CompositionLocalProvider(LocalDensity provides Density(density.density * k, fontScale = 1f)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp)) {
                if (browsing && rooms.isNotEmpty()) {
                    BasicText("Open matches", style = brandType(900, 36.sp, Brand.Black))
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        rooms.forEach { r ->
                            Row(
                                Modifier.fillMaxWidth().press(r.text) { r.onOpen() }.padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                BasicText(r.text, Modifier.weight(1f), style = brandType(700, 14.sp, Brand.Black))
                                BasicText(r.action, style = brandType(900, 14.sp, Brand.White))
                            }
                        }
                    }
                } else {
                    BasicText(PLAYER_NAMES[who] ?: who, style = brandType(900, 36.sp, Brand.Black), maxLines = 1)
                    BasicText("versus", style = brandType(500, 26.sp, Brand.Black))
                    Spacer(Modifier.height(8.dp))
                    Linked(players, levels, mark = true)
                    Spacer(Modifier.height(8.dp))
                    BasicText(article, style = brandType(500, 26.sp, Brand.Black))
                    Spacer(Modifier.height(4.dp))
                    Linked(modes, settings)
                    val open = browse ?: if (rooms.isNotEmpty()) ({ browsing = true }) else null
                    if (open != null) {
                        BasicText(
                            "Open matches",
                            Modifier.press("browse") { open() }.padding(top = 10.dp, bottom = 4.dp),
                            style = brandType(700, 14.sp, Brand.Black),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
                if (note.isNotEmpty()) {
                    BasicText(note, Modifier.padding(bottom = 6.dp), style = brandType(700, 13.sp, Brand.Black))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    ArrowButton("BACK", forward = false) { if (browsing) browsing = false else onBack() }
                    if (!browsing) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (offline != null) ArrowButton("OFFLINE", forward = false, onTap = offline)
                            if (online != null) ArrowButton("ONLINE", forward = true, onTap = online)
                        }
                    }
                }
                FitText(word, Brand.Black, Modifier.fillMaxWidth().padding(top = 8.dp), maxSize = 64.sp)
            }
        }
    }
}

/**
 * A list, with a second list joined to its selected row by the blob.
 * The second list slides so its selected item sits on that same row.
 */
@Composable
private fun Linked(left: List<Choice>, right: List<Choice>, mark: Boolean = false) {
    val row = left.indexOfFirst { it.selected }
    // Only a single pick can carry a second list.
    val shift = row - right.indexOfFirst { it.selected }.coerceAtLeast(0)
    Box(Modifier.fillMaxWidth()) {
        Column {
            left.forEachIndexed { i, c ->
                Row(Modifier.height(ROW).width(222.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(
                        (if (mark && c.selected) "${c.label} +" else c.label).replace(" / ", " /"),
                        Modifier.press(c.label) { c.onPick() },
                        style = brandType(900, 22.sp, if (c.selected) Brand.Black else Brand.White),
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(Modifier.weight(1f))
                    if (i == row && right.isNotEmpty()) Blob(Modifier.padding(end = 4.dp).size(30.dp, 18.dp))
                }
            }
        }
        right.forEachIndexed { i, c ->
            Row(
                Modifier.offset(x = 230.dp, y = ROW * (shift + i)).height(ROW).press(c.label) { c.onPick() },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    c.label,
                    style = brandType(900, 20.sp, if (c.selected) Brand.Black else Brand.White),
                    maxLines = 1,
                    softWrap = false,
                )
                if (c.selected) Asterisk(Modifier.padding(start = 4.dp).size(13.dp))
            }
        }
    }
}

/** The label is knocked out of the arrow's solid bar: bottom when down-left, top when up-right. */
@Composable
private fun ArrowButton(label: String, forward: Boolean, onTap: () -> Unit) {
    Box(Modifier.size(68.dp).press(label) { onTap() }) {
        ArrowGlyph(68.dp, Brand.White, forward)
        Box(
            Modifier.align(if (forward) Alignment.TopCenter else Alignment.BottomCenter).height(21.dp),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(label, style = brandType(900, 11.sp, Brand.Orange), maxLines = 1, softWrap = false)
        }
    }
}

/** Marks the chosen setting. */
@Composable
private fun Asterisk(modifier: Modifier, color: Color = Brand.Black) {
    Canvas(modifier) {
        val r = size.minDimension / 2f
        for (i in 0 until 4) {
            rotate(i * 45f) {
                drawLine(color, Offset(center.x - r, center.y), Offset(center.x + r, center.y), 3.dp.toPx())
            }
        }
    }
}

/** Three slanted ovals: joins the two lists. */
@Composable
private fun Blob(modifier: Modifier) {
    Canvas(modifier) {
        val oval = Size(size.width * 0.34f, size.height)
        for (i in 0 until 3) {
            val at = Offset(i * size.width * 0.33f, 0f)
            rotate(30f, pivot = Offset(at.x + oval.width / 2f, oval.height / 2f)) {
                drawOval(Brand.Black, at, oval)
            }
        }
    }
}
