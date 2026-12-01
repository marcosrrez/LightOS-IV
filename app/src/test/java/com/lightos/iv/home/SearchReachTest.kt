package com.lightos.iv.home

import com.lightos.iv.data.HomeLayoutConfig
import com.lightos.iv.data.SearchSpot
import com.lightos.iv.data.SearchStyle
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchReachTest {
    private val reach = SearchReach(width = 356f, room = 100f, railOnLeft = false)

    @Test fun staysClearOfTheEdgeIndex() {
        assertEquals(11f, reach.middle(SearchSpot(x = 0f)).x, 0f)
        assertEquals(320f, reach.middle(SearchSpot(x = 1f)).x, 0f)
        val other = SearchReach(width = 356f, room = 100f, railOnLeft = true)
        assertEquals(36f, other.middle(SearchSpot(x = 0f)).x, 0f)
        assertEquals(345f, other.middle(SearchSpot(x = 1f)).x, 0f)
    }

    @Test fun thePullsAreGentle() {
        assertEquals(SearchSpot(0.5f, 0f), reach.spotAt(172f, 7f))
        assertEquals(178f, reach.middle(SearchSpot()).x, 0f)
        assertEquals(SearchSpot(168f / 356f, 9f), reach.spotAt(168f, 9f))
        assertEquals(SearchSpot(0f, 100f), reach.spotAt(-50f, 500f))
        assertEquals(SearchSpot(1f, 0f), reach.spotAt(900f, -50f))
    }

    @Test fun neverFailsWithoutRoom() {
        val none = SearchReach(width = 0f, room = -5f, railOnLeft = false)
        assertEquals(0f, none.middle(SearchSpot(0.5f, 40f)).y, 0f)
    }

    @Test fun homesSavedBeforeThisKeepTheirText() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString(HomeLayoutConfig.serializer(), """{"align":"Left","showSearch":false}""")
        assertEquals(SearchStyle.Text, old.searchStyle)
        assertEquals(false, old.showSearch)
        val new = old.copy(searchStyle = SearchStyle.Icon, searchSpot = SearchSpot(0.25f, 30f))
        val serializer = HomeLayoutConfig.serializer()
        assertEquals(new, json.decodeFromString(serializer, json.encodeToString(serializer, new)))
    }
}
