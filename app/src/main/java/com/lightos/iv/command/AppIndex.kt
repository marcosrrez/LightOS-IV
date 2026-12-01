package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.ToolId

/** Anything that can be opened by name. LightOS tools sit beside apps as equals. */
sealed interface IndexEntry {
    val label: String

    /** Where it's listed. A work copy stays beside the owner's own. */
    val listedAs: String get() = label
    val key: String

    data class App(val app: AppEntry) : IndexEntry {
        override val label get() = app.fullName
        override val listedAs get() = app.name
        override val key get() = app.key
    }

    data class Tool(val tool: ToolId) : IndexEntry {
        override val label get() = tool.listName
        override val key get() = "tool:${tool.name}"
    }
}

/** Apps and tools by first letter, A to Z, then '#' for everything else. */
class AppIndex private constructor(val groups: Map<Char, List<IndexEntry>>) {
    val letters: List<Char> = groups.keys.toList()

    companion object {
        const val OTHER = '#'

        fun letterOf(name: String): Char {
            val c = AppSearch.normalize(name).firstOrNull()?.uppercaseChar() ?: return OTHER
            return if (c in 'A'..'Z') c else OTHER
        }

        fun build(apps: List<AppEntry>, tools: List<ToolId> = ToolId.entries): AppIndex {
            val entries = tools.map { IndexEntry.Tool(it) } + apps.map { IndexEntry.App(it) }
            val grouped = entries.sortedWith(compareBy({ AppSearch.normalize(it.listedAs) }, { it.label != it.listedAs }))
                .groupBy { letterOf(it.listedAs) }
            val order = grouped.keys.sortedBy { if (it == OTHER) '{' else it }
            return AppIndex(order.associateWith { grouped.getValue(it) })
        }
    }
}
