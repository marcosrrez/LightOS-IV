package com.lightos.iv.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import com.lightos.iv.data.WORDS_PER_PAGE
import com.lightos.iv.design.Space

/** How many words a page holds, and how tall each one's row is. */
internal data class WordsFit(val perPage: Int, val row: Dp)

/**
 * Seven words where there's room for them. Rows give way first, all alike and down to [min];
 * after that a page holds fewer. No word is ever squeezed below what a thumb can hit.
 */
internal fun fitWords(available: Dp, min: Dp): WordsFit {
    val perPage = (available / min).toInt().coerceIn(1, WORDS_PER_PAGE)
    return WordsFit(perPage, (available / perPage).coerceAtMost(Space.row).coerceAtLeast(min))
}
