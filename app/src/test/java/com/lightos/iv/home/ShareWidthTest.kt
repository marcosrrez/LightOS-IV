package com.lightos.iv.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareWidthTest {
    @Test fun everythingFits() = assertEquals(listOf(50, 160, 60), shareWidth(listOf(50, 160, 60), 300))
    @Test fun onlyTheLongestGivesWay() = assertEquals(listOf(50, 190, 60), shareWidth(listOf(50, 400, 60), 300))
    @Test fun longOnesShareEqually() = assertEquals(listOf(125, 50, 125), shareWidth(listOf(200, 50, 300), 300))
    @Test fun none() = assertTrue(shareWidth(emptyList(), 300).isEmpty())
    @Test fun neverOverflows() = assertTrue(shareWidth(listOf(200, 200, 200), 100).sum() <= 100)
}
