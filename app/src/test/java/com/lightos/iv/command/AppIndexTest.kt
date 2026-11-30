package com.lightos.iv.command

import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.ToolId
import org.junit.Assert.assertEquals
import org.junit.Test

class AppIndexTest {
    private val apps = listOf("Maps", "Éclair", "2FAS Auth", "Nike", "微信").map { AppEntry(it, "pkg.$it") }
    private val index = AppIndex.build(apps, listOf(ToolId.Notes))

    @Test fun lettersInOrderWithOtherLast() = assertEquals(listOf('E', 'M', 'N', '#'), index.letters)
    @Test fun toolsSitBesideApps() = assertEquals(listOf("Nike", "Notes"), index.groups.getValue('N').map { it.label })
    @Test fun everythingIsReachable() = assertEquals(apps.size + 1, index.groups.values.sumOf { it.size })
}
