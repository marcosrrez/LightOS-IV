package com.lightos.iv.design

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.em

/** How far up a colon goes to sit midway between the figures. */
private const val COLON_RISE_EM = 0.115f

/**
 * A time whose colon sits level with its figures. Public Sans has no raised colon, and
 * shifting its baseline makes the line taller and moves everything below. So the time is
 * laid out twice: once without its colon, and once with nothing else, drawn higher.
 * [airy] gives the colon a little more room, for the home clock.
 */
@Composable
fun TimeText(
    time: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Light.palette.ink,
    airy: Boolean = false,
) {
    Box(modifier) {
        LText(part(time, airy, colon = false), style, color = color, maxLines = 1)
        LText(
            part(time, airy, colon = true), style, color = color, maxLines = 1,
            modifier = Modifier
                // The whole time is already read from the other.
                .clearAndSetSemantics { }
                .graphicsLayer { translationY = -COLON_RISE_EM * style.fontSize.toPx() },
        )
    }
}

/** The same layout either way. What isn't wanted is clear, and casts no shadow on Glass. */
private fun part(time: String, airy: Boolean, colon: Boolean): AnnotatedString = buildAnnotatedString {
    append(time)
    val at = time.indexOf(':')
    val hidden = SpanStyle(color = Color.Transparent, shadow = Shadow.None)
    if (at < 0) {
        if (colon) addStyle(hidden, 0, time.length)
        return@buildAnnotatedString
    }
    // The clock's own spacing is -0.035em. Beside the colon it's 0.02em looser.
    if (airy) addStyle(SpanStyle(letterSpacing = (-0.015).em), (at - 1).coerceAtLeast(0), at + 1)
    if (colon) {
        addStyle(hidden, 0, at)
        addStyle(hidden, at + 1, time.length)
    } else {
        addStyle(hidden, at, at + 1)
    }
}
