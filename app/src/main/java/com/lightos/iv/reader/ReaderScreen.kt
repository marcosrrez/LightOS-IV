package com.lightos.iv.reader

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.lightos.iv.design.LText
import com.lightos.iv.design.Light
import com.lightos.iv.design.Space
import com.lightos.iv.design.TextAction
import com.lightos.iv.design.ToolFrame

/** A page being read, from a tap on a web result. */
sealed interface Reading {
    val url: String
    val title: String
    data class Loading(override val url: String, override val title: String) : Reading
    data class Ready(override val url: String, val page: ReadablePage) : Reading {
        override val title get() = page.title
    }
    data class Failed(override val url: String, override val title: String) : Reading
}

/**
 * The page as words, in LightOS's own reading type, with nothing else on it. The browser is
 * one tap away, at the bottom by the thumb, for anything the words leave out.
 */
@Composable
fun ReaderScreen(reading: Reading, onBrowser: () -> Unit, onClose: () -> Unit) {
    val t = Light.type
    val soft = Light.palette.inkSoft
    ToolFrame(null) {
        key(reading.url) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.gutterTool)
                    .padding(bottom = Space.s24)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                when (reading) {
                    is Reading.Loading -> {
                        LText(reading.title, t.title, modifier = Modifier.semantics { heading() })
                        LText("Getting the words", t.caption, color = soft, modifier = Modifier.padding(top = Space.s8))
                    }
                    is Reading.Failed -> {
                        LText(reading.title, t.title, modifier = Modifier.semantics { heading() })
                        LText(
                            "This page doesn’t share its words here. It may need a sign-in or a subscription, " +
                                "or only show in a browser.",
                            t.reading,
                            color = soft,
                            modifier = Modifier.padding(top = Space.s12),
                        )
                    }
                    is Reading.Ready -> Page(reading.page)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = Space.gutterTool - Space.s12, end = Space.gutterTool - Space.s12, bottom = Space.s8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { TextAction("Open in browser", onClick = onBrowser) }
            TextAction("Close", color = soft, onClick = onClose)
        }
    }
}

@Composable
private fun Page(page: ReadablePage) {
    val t = Light.type
    val soft = Light.palette.inkSoft
    LText(listOfNotNull(page.site, page.byline).joinToString(" · "), t.caption, color = soft)
    LText(page.title, t.title, modifier = Modifier.padding(top = Space.s8).semantics { heading() })
    SelectionContainer {
        Column(Modifier.padding(top = Space.s16), verticalArrangement = Arrangement.spacedBy(Space.s16)) {
            page.blocks.forEach { block ->
                when (block) {
                    is ReadablePage.Block.Heading -> LText(
                        block.text, t.item,
                        modifier = Modifier.padding(top = Space.s8).semantics { heading() },
                    )
                    is ReadablePage.Block.Para -> LText(block.text, t.reading)
                    is ReadablePage.Block.Item -> Row {
                        LText("•", t.reading, color = soft, modifier = Modifier.padding(end = Space.s8))
                        LText(block.text, t.reading)
                    }
                    is ReadablePage.Block.Quote -> LText(
                        block.text, t.reading, color = soft,
                        modifier = Modifier.padding(start = Space.s16),
                    )
                }
            }
        }
    }
}
