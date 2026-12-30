package app.taiga.games

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One item in a list. Selected is black, available is white. */
class Choice(val label: String, val selected: Boolean, val onPick: () -> Unit)

class SetupRoom(val text: String, val action: String, val onOpen: () -> Unit)

/**
 * The one setup screen, read as a sentence: "Aryan K versus … in a …".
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
    note: String = "",
    rooms: List<SetupRoom> = emptyList(),
    browse: (() -> Unit)? = null,
) {
    val article = if (modes.firstOrNull { it.selected }?.label?.startsWith("8") == true) "in an" else "in a"
    Column(
        Modifier
            .fillMaxSize()
            .background(Brand.Orange)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            BasicText(PLAYER_NAMES[who] ?: who, style = brandType(900, 44.sp, Brand.Black))
            BasicText("versus", style = brandType(500, 44.sp, Brand.Black))
            Spacer(Modifier.height(12.dp))
            players.forEach { ChoiceLine(it, mark = true) }
            Spacer(Modifier.height(16.dp))
            BasicText(article, style = brandType(500, 44.sp, Brand.Black))
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) { modes.forEach { ChoiceLine(it) } }
                if (settings.isNotEmpty()) {
                    Blob(Modifier.padding(end = 16.dp, bottom = 14.dp).size(40.dp, 24.dp))
                    Column(Modifier.width(120.dp)) {
                        settings.forEach { s ->
                            Row(Modifier.press(s.label) { s.onPick() }.padding(vertical = 8.dp)) {
                                BasicText(s.label, style = brandType(900, 20.sp, if (s.selected) Brand.Black else Brand.White))
                                if (s.selected) Asterisk(Modifier.padding(start = 4.dp).size(16.dp))
                            }
                        }
                    }
                }
            }
            if (rooms.isNotEmpty()) Spacer(Modifier.height(24.dp))
            rooms.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().press(r.text) { r.onOpen() }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    BasicText(r.text, Modifier.weight(1f), style = brandType(700, 14.sp, Brand.Black))
                    BasicText(r.action, style = brandType(900, 14.sp, Brand.White))
                }
            }
            if (browse != null) {
                BasicText(
                    "Open matches",
                    Modifier.press("browse") { browse() }.padding(vertical = 16.dp),
                    style = brandType(700, 14.sp, Brand.Black),
                )
            }
        }
        if (note.isNotEmpty()) {
            BasicText(note, Modifier.padding(vertical = 8.dp), style = brandType(700, 13.sp, Brand.Black))
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            ArrowButton("BACK", forward = false, onTap = onBack)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (offline != null) ArrowButton("OFFLINE", forward = false, onTap = offline)
                if (online != null) ArrowButton("ONLINE", forward = true, onTap = online)
            }
        }
        FitText(word, Brand.Black, Modifier.fillMaxWidth().padding(top = 8.dp))
    }
}

@Composable
private fun ChoiceLine(c: Choice, mark: Boolean = false) {
    BasicText(
        if (mark && c.selected) "${c.label} +" else c.label,
        Modifier.press(c.label) { c.onPick() }.padding(vertical = 6.dp),
        style = brandType(900, 22.sp, if (c.selected) Brand.Black else Brand.White),
    )
}

@Composable
private fun ArrowButton(label: String, forward: Boolean, onTap: () -> Unit) {
    Column(
        Modifier.width(56.dp).press(label) { onTap() },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ArrowGlyph(56.dp, Brand.White, forward)
        FitText(label, Brand.White, Modifier.fillMaxWidth(), maxSize = 16.sp)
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
