package com.lightos.iv.command

import android.content.Intent
import android.net.Uri

/** Goes straight to the results. LightOS's search and the assistant both search the web this way. */
object WebSearch {
    /**
     * Returns what [start] does. Android's own web search only comes second: apps may fill in the
     * words and wait for another tap. Throws if nothing can open either.
     */
    fun open(query: String, start: (Intent) -> Boolean): Boolean = try {
        start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}")))
    } catch (_: Exception) {
        start(Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", query))
    }
}
