package com.lightos.iv.screens

import com.lightos.iv.data.SearchStyle
import com.lightos.iv.reader.ReadablePage
import com.lightos.iv.reader.Reading
import com.lightos.iv.data.SearchSpot
import android.Manifest
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Insets
import android.net.Uri
import android.os.Looper
import android.view.WindowInsets
import android.provider.AlarmClock
import android.provider.CalendarContract.Instances
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.github.takahirom.roborazzi.captureRoboImage
import com.lightos.iv.ConfirmRequest
import com.lightos.iv.Feel
import com.lightos.iv.LightOsApp
import com.lightos.iv.LightOsViewModel
import com.lightos.iv.MainActivity
import com.lightos.iv.Screen
import com.lightos.iv.Sheet
import com.lightos.iv.agent.AgentErrors
import com.lightos.iv.agent.AgentEvent
import com.lightos.iv.agent.Confirmation
import com.lightos.iv.agent.LlmException
import com.lightos.iv.agent.PhoneText
import com.lightos.iv.agent.tools.MakeDirectCallTool
import com.lightos.iv.agent.tools.SendSmsTool
import com.lightos.iv.agent.ToolHost
import com.lightos.iv.agent.ToolSteps
import com.lightos.iv.agent.tools.allTools
import com.lightos.iv.inbox.Handle
import com.lightos.iv.inbox.Inbox
import com.lightos.iv.inbox.Line
import com.lightos.iv.inbox.Seen
import com.lightos.iv.answers.Answer
import com.lightos.iv.answers.Match
import com.lightos.iv.answers.Link
import com.lightos.iv.answers.Fact
import com.lightos.iv.command.Lookup
import com.lightos.iv.command.STARTERS
import com.lightos.iv.command.WebSearch
import com.lightos.iv.data.AgentConfig
import com.lightos.iv.data.AppEntry
import com.lightos.iv.data.FormDrafts
import com.lightos.iv.data.HomeAlign
import com.lightos.iv.data.HomePlacement
import com.lightos.iv.data.HomeSlot
import com.lightos.iv.data.Ritual
import com.lightos.iv.data.ToolId
import com.lightos.iv.design.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone

/**
 * Draws the real app's screens to PNGs, for looking at before a build is installed. It
 * doesn't compare them. Everything shown is made up: never put anyone's real data here.
 * Gestures, haptics, wallpaper and other apps still need a phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-420dpi")
class ScreensTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val zoneBefore = TimeZone.getDefault()
    private lateinit var vm: LightOsViewModel
    private val app get() = RuntimeEnvironment.getApplication() as LightOsApp

    @After fun restoreZone() = TimeZone.setDefault(zoneBefore)

    /**
     * Android keeps the first Application it makes view models for. Each test has its own,
     * so without this every later test would show the first one's settings.
     */
    @Before fun forgetLastApp() {
        FakeCalendar.broken = false
        val factory = ViewModelProvider.AndroidViewModelFactory::class.java
        factory.declaredFields.filter { it.type == factory }.forEach {
            it.isAccessible = true
            it.set(null, null)
        }
    }

    /** Picks a time zone where it's [hour] o'clock now, so the time of the build never matters. */
    private fun atHour(hour: Int) {
        val utc = ZonedDateTime.now(ZoneOffset.UTC).hour
        val offset = Math.floorMod(hour - utc + 11, 24) - 11
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.ofHours(offset)))
    }

    private fun open(
        surface: Surface = Surface.Matte,
        hour: Int = 20,
        fontScale: Float = 1f,
        words: List<HomeSlot> = WORDS,
        calendar: Boolean = true,
        rituals: List<Ritual>? = null,
        apps: List<AppEntry> = APPS,
        bold: Boolean = false,
        bars: Boolean = false,
        body: () -> Unit,
    ) {
        atHour(hour)
        RuntimeEnvironment.setFontScale(fontScale)
        if (calendar) shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        Robolectric.setupContentProvider(FakeCalendar::class.java, "com.android.calendar")
        app.settingsRepo.setAutoReport(false)
        app.settingsRepo.setSurface(surface)
        app.settingsRepo.setSlots(words)
        app.settingsRepo.setRituals(rituals ?: sampleRituals())
        compose.waitUntil(10_000) { app.appRepo.loaded.value }
        // There are no installed apps here, so these stand in for them.
        @Suppress("UNCHECKED_CAST")
        val list = app.appRepo.javaClass.getDeclaredField("_apps").apply { isAccessible = true }
            .get(app.appRepo) as MutableStateFlow<List<AppEntry>>
        list.value = apps
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { vm = ViewModelProvider(it)[LightOsViewModel::class.java] }
            assertSame("The screens belong to another test", app, vm.getApplication<LightOsApp>())
            if (bars) withBars(scenario)
            if (bold) scenario.onActivity { activity ->
                // What Android's bold text setting does.
                val config = Configuration(activity.resources.configuration).apply { fontWeightAdjustment = 300 }
                @Suppress("DEPRECATION")
                activity.resources.updateConfiguration(config, activity.resources.displayMetrics)
                activity.window.decorView.dispatchConfigurationChanged(config)
            }
            compose.waitForIdle()
            body()
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        // Files and the calendar are read off the main thread.
        Thread.sleep(300)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("${System.getProperty("screens.dir")}/$name.png")
    }

    /** For work that comes back to the main thread, which waiting alone doesn't run. */
    private fun waitFor(done: () -> Boolean) = compose.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idle()
        done()
    }

    /** Somewhere on screen, whatever closed layers also hold it. */
    private fun assertShown(text: String) {
        val all = compose.onAllNodesWithText(text)
        val shown = all.fetchSemanticsNodes().indices.any { i -> runCatching { all[i].assertIsDisplayed() }.isSuccess }
        assertTrue("“$text” isn’t on screen", shown)
    }

    /** Opening LightOS itself may be on the list. */
    private fun forgetStarted() {
        while (shadowOf(app).nextStartedActivity != null) Unit
    }

    private fun search(text: String) {
        vm.openCommand()
        compose.waitForIdle()
        if (text.isNotEmpty()) compose.onNode(hasSetTextAction()).performTextInput(text)
    }

    @Test fun homeOnEverySurface() = open {
        Surface.entries.forEach {
            vm.setSurface(it)
            shot("home-${it.key}")
        }
    }

    @Test fun homeSwipe() = open {
        compose.onAllNodesWithText("Focus").onFirst().performTouchInput {
            swipeRight(startX = width * 0.3f, endX = width * 0.3f + 600f)
        }
        shot("home-swipe")
    }

    @Test fun allAppsWithoutAGesture() = open {
        compose.onNodeWithContentDescription("All apps").performSemanticsAction(SemanticsActions.OnClick)
        shot("drawer-by-button")
        compose.onNodeWithText("Calculator").assertIsDisplayed()
    }

    @Test fun layoutChoicesSayWhichIsOn() = open {
        vm.openSheet(Sheet.ArrangeWords)
        compose.onNodeWithText("Center").assertIsSelected()
        compose.onNodeWithText("Left").assertIsNotSelected()
        vm.closeSheet()
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onAllNodesWithText("Date").onLast().performScrollTo()
        compose.onNodeWithText("Date").assertIsOn()
    }

    @Test fun homeLongNames() = open(
        words = listOf("Configuración", "Calculadora", "Correo electrónico", "Mensajes de la familia").map { HomeSlot.App(it, "test.phone", "Main") },
    ) { shot("home-long-names") }

    @Test fun wordThatWasRenamed() = open {
        vm.openSheet(Sheet.Word(2))
        shot("sheet-word-renamed")
    }

    @Test fun assistantSetup() = open {
        vm.open(Screen.Settings)
        compose.onNodeWithText("Set up").performScrollTo().performClick()
        compose.onNodeWithText("Save assistant").performScrollTo()
        shot("settings-assistant")
    }

    @Test fun focusLargestText() = open(fontScale = 2f) {
        vm.open(Screen.Focus)
        shot("focus-200")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-320dpi")
    fun smallPhone() = open {
        shot("small-home")
        vm.open(Screen.Focus)
        shot("small-focus")
        vm.open(Screen.Today)
        shot("small-today")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-320dpi")
    fun smallPhoneLargeText() = open(fontScale = 1.3f) {
        shot("small-home-130")
        vm.openSheet(Sheet.ArrangeWords)
        shot("small-layout-130")
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-320dpi")
    fun smallPhoneLargestText() = open(fontScale = 2f) { shot("small-home-200") }

    private fun pauseFirst(app: String) = vm.setPaused("test.${app.lowercase()}", true)

    @Test fun ritualForm() = open(rituals = emptyList()) {
        vm.open(Screen.Today)
        compose.onNodeWithText("Add a ritual").performClick()
        shot("ritual-new")
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[fields.fetchSemanticsNodes().size - 3].performTextInput("After I brush my teeth")
        fields[fields.fetchSemanticsNodes().size - 2].performTextInput("read one page")
        fields[fields.fetchSemanticsNodes().size - 1].performTextInput("a reader")
        shot("ritual-filled")
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        val saved = vm.rituals.value.single()
        assertEquals(listOf("Read one page", "brush my teeth", "a reader"), listOf(saved.title, saved.cue, saved.becoming))
        compose.onNodeWithText("Read one page").performClick()
        compose.onNodeWithText("Becoming a reader", substring = true).assertIsDisplayed()
    }

    @Test fun editingKeepsTheDays() = open {
        val before = vm.rituals.value.first()
        vm.saveRitual(before.id, "Read two pages", before.cue, before.becoming)
        assertEquals(before.copy(title = "Read two pages"), vm.rituals.value.first())
    }

    @Test fun ritualSheets() = open {
        vm.open(Screen.Today)
        vm.openSheet(Sheet.RitualMenu(2))
        shot("ritual-menu")
    }

    @Test fun ritualFormLargestText() = open(fontScale = 2f) {
        vm.open(Screen.Today)
        vm.openSheet(Sheet.EditRitual(1))
        shot("ritual-edit-200")
    }

    @Test fun ritualsOnPaper() = open(surface = Surface.Paper, calendar = false) {
        vm.open(Screen.Today)
        shot("rituals-paper")
    }

    @Test fun pausesBeforeOpening() = open {
        pauseFirst("Maps")
        compose.onAllNodesWithText("Maps").onFirst().performClick()
        shot("pause")
        compose.onNodeWithText("Open Maps?").assertIsDisplayed()
        compose.onNodeWithText("Not now").performClick()
        compose.waitForIdle()
        assertNull(vm.pause.value)
    }

    @Test fun pauseLargestTextOnGlass() = open(surface = Surface.Glass, fontScale = 2f) {
        pauseFirst("Maps")
        compose.onAllNodesWithText("Maps").onFirst().performClick()
        shot("pause-200-glass")
    }

    @Test fun onlyChosenAppsPause() = open {
        pauseFirst("Maps")
        compose.onAllNodesWithText("Camera").onFirst().performClick()
        compose.waitForIdle()
        assertNull(vm.pause.value)
    }

    @Test fun tappingTheWordOpensIt() = open {
        // Paused, so there's something to see: the made-up apps can't really open.
        pauseFirst("Maps")
        search("Ma")
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTouchInput { click(Offset(60f, centerY)) }
        compose.waitForIdle()
        assertEquals("Maps", vm.pause.value?.name)
    }

    @Test fun tappingPastTheWordDoesNothing() = open {
        pauseFirst("Maps")
        search("Ma")
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTouchInput { click(Offset(width - 20f, centerY)) }
        compose.waitForIdle()
        assertNull(vm.pause.value)
    }

    @Test fun answersInPlace() = open {
        vm.findAnswer = { lookup ->
            when (lookup) {
                is Lookup.About -> Answer("Ada Lovelace", "Ada Lovelace was an English mathematician and writer, known for her work on Charles Babbage’s proposed computer, the Analytical Engine.", "Wikipedia", "https://example.com", "English mathematician (1815–1852)")
                is Lookup.Weather -> Answer("Denver, Colorado, United States", "44° now, mostly clear.\nToday: high 62°, low 24°, 0% chance of rain or snow.\nTomorrow: high 56°, low 33°, 10% chance of rain or snow.", "Open-Meteo", "https://example.com")
            }
        }
        search("Who was Ada Lovelace?")
        shot("search-question")
        compose.onNodeWithText("Look it up").performClick()
        shot("answer-article")
        compose.onNodeWithText("English mathematician (1815–1852)").assertIsDisplayed()
        // The article reads as words here; one it can't read says so, with the browser a tap away.
        vm.fetchReadable = { null }
        compose.onNodeWithText("Read more on Wikipedia").performClick()
        compose.waitForIdle()
        assertTrue(vm.reading.value is Reading.Failed)
        shot("reader-failed")
        assertNull("Nothing leaves LightOS until asked", shadowOf(app).nextStartedActivity)
        compose.onNodeWithText("Open in browser").performClick()
        compose.waitForIdle()
        assertEquals("https://example.com", shadowOf(app).nextStartedActivity?.dataString)
        vm.closeReading()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("weather in Denver")
        compose.waitForIdle()
        assertNull("A new question clears the old answer", vm.answer.value)
        compose.onAllNodesWithText("Weather").onLast().performClick()
        shot("answer-weather")
    }

    @Test fun aNameWithSeveralMeaningsOffersThem() = open {
        val asked = mutableListOf<Lookup>()
        vm.findAnswer = { lookup ->
            asked += lookup
            when ((lookup as Lookup.About).subject) {
                "Spike Lee" -> Answer("Spike Lee", "Spike Lee is an American filmmaker.", "Wikipedia", "https://example.com/lee", "American filmmaker (born 1957)")
                else -> Answer(
                    "Spike", "", "Wikipedia", "https://example.com/spike",
                    matches = listOf(
                        Match("Spike Lee", "American filmmaker (born 1957)"),
                        Match("Spike Jonze", "American filmmaker"),
                        Match("Spike Milligan", "Comedian and writer"),
                    ),
                )
            }
        }
        search("who is spike")
        compose.onNodeWithText("Look it up").performClick()
        compose.waitForIdle()
        shot("answer-meanings")
        compose.onNodeWithText("“Spike” could mean").assertIsDisplayed()
        compose.onNodeWithText("See all on Wikipedia").assertIsDisplayed()
        compose.onNodeWithText("Spike Lee").performClick()
        compose.waitForIdle()
        assertEquals(Lookup.About("Spike Lee"), asked.last())
        compose.onNodeWithText("Read more on Wikipedia").assertIsDisplayed()
        compose.onNodeWithText("Clear").performClick()
        compose.waitForIdle()
        assertNull("Clear empties the question for a new one", vm.answer.value)
    }

    @Test fun claudeWritesASentenceAboveWebResults() = open {
        var briefed: List<Link>? = null
        vm.findWeb = { _, q ->
            Answer(
                q, "", "Brave Search", "https://search.brave.com/search?q=x",
                links = listOf(
                    Link("Arsenal 2–1 Chelsea: match report", "https://example.com/report", "example.com", "Arsenal came from behind to win at the Emirates on Saturday…"),
                    Link("Fixtures and results", "https://example.org/fixtures", "example.org", "Every match this season, with scores and dates."),
                ),
            )
        }
        vm.writeBrief = { _, _, links ->
            briefed = links
            "Yes. Arsenal beat Chelsea 2–1 at the Emirates on Saturday, coming from behind [1]."
        }
        vm.setAgentConfig(AgentConfig(apiKey = "made-up-key"))
        kotlinx.coroutines.runBlocking { app.settingsRepo.setSearchKey("made-up-key") }
        search("did arsenal win")
        compose.onNodeWithText("Search the web").performClick()
        compose.waitForIdle()
        assertEquals("Claude reads the same results the owner sees", 2, briefed?.size)
        shot("answer-web-brief")
        compose.onNodeWithText("Claude, from these results").assertIsDisplayed()
        compose.onNodeWithText("1 · example.com", substring = true).assertIsDisplayed()
    }

    @Test fun webResultsShowHereWithTheOwnersBraveKey() = open {
        var asked: Pair<String, String>? = null
        vm.findWeb = { key, q ->
            asked = key to q
            Answer(
                q, "", "Brave Search", "https://search.brave.com/search?q=x",
                links = listOf(
                    Link("Arsenal 2–1 Chelsea: match report", "https://example.com/report", "example.com", "Arsenal came from behind to win at the Emirates on Saturday…"),
                    Link("Fixtures and results", "https://example.org/fixtures", "example.org", "Every match this season, with scores and dates."),
                    Link("Arsenal F.C.", "https://example.net/arsenal", "example.net", null),
                ),
            )
        }
        kotlinx.coroutines.runBlocking { app.settingsRepo.setSearchKey("made-up-key") }
        search("arsenal result")
        compose.onNodeWithText("Search the web").performClick()
        compose.waitForIdle()
        assertEquals("made-up-key" to "arsenal result", asked)
        shot("answer-web")
        compose.onNodeWithText("See all results").assertIsDisplayed()
        compose.onNodeWithText("arsenal result").assertIsDisplayed()
        compose.onAllNodesWithText(STARTERS.first().label).assertCountEquals(0)
        // A result opens as words in LightOS, not in another app.
        vm.fetchReadable = { url ->
            ReadablePage(
                url, "Fixtures and results", "Example Sport", "A. Writer",
                listOf(
                    ReadablePage.Block.Para("Every match this season, with the scores and the dates, kept up to date after each game."),
                    ReadablePage.Block.Heading("December"),
                    ReadablePage.Block.Item("Brentford 1–1 Arsenal"),
                    ReadablePage.Block.Item("Arsenal 2–0 Everton"),
                    ReadablePage.Block.Quote("“We wanted more from today,” the manager said."),
                    ReadablePage.Block.Para("The next fixture is at home on Saturday, kicking off at three in the afternoon."),
                ),
            )
        }
        compose.onNodeWithText("Fixtures and results").performClick()
        compose.waitForIdle()
        assertTrue(vm.reading.value is Reading.Ready)
        shot("reader-page")
        assertNull("Nothing leaves LightOS until asked", shadowOf(app).nextStartedActivity)
        compose.onNodeWithText("Brentford 1–1 Arsenal").assertIsDisplayed()
        compose.onNodeWithText("Example Sport · A. Writer").assertIsDisplayed()
        compose.onNodeWithText("Open in browser").performClick()
        compose.waitForIdle()
        assertEquals("https://example.org/fixtures", shadowOf(app).nextStartedActivity?.dataString)
        // The reader's Close, over the results' own.
        compose.onAllNodesWithText("Close").onLast().performClick()
        compose.waitForIdle()
        assertNull(vm.reading.value)
        compose.onNodeWithText("See all results").assertIsDisplayed()
    }

    @Test fun aCardAboutTheThingComesFirst() = open {
        vm.findWeb = { _, q ->
            Answer(
                q, "", "Brave Search", "https://search.brave.com/search?q=x",
                links = listOf(
                    Link("Will Smith - Wikipedia", "https://example.org/will", "example.org", "Willard Carroll Smith II is an American actor…"),
                    Link("Will Smith (@willsmith)", "https://example.com/ws", "example.com", null),
                ),
                fact = Fact(
                    "Will Smith", "American actor and rapper",
                    "Willard Carroll Smith II is an American actor, rapper and film producer, known for comedy and drama alike.",
                    listOf("Born" to "September 25, 1968", "Height" to "1.88 m"),
                    "https://example.org/will",
                ),
            )
        }
        kotlinx.coroutines.runBlocking { app.settingsRepo.setSearchKey("made-up-key") }
        search("will smith height")
        compose.onNodeWithText("Search the web").performClick()
        compose.waitForIdle()
        shot("answer-web-card")
        compose.onNodeWithText("American actor and rapper").assertIsDisplayed()
        compose.onNodeWithText("1.88 m").assertIsDisplayed()
    }

    @Test fun choosingABraveKey() = open {
        vm.openSheet(Sheet.SearchKey)
        compose.waitForIdle()
        shot("sheet-search-key")
        compose.onNode(hasSetTextAction()).performTextInput("made-up-key")
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        Thread.sleep(200)
        compose.waitForIdle()
        assertEquals("made-up-key", vm.searchKey.value)
        vm.openSheet(Sheet.SearchKey)
        compose.waitForIdle()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        Thread.sleep(200)
        compose.waitForIdle()
        assertNull(vm.searchKey.value)
    }

    @Test fun nothingIsLookedUpWhileTyping() = open {
        var asked = 0
        vm.findAnswer = { asked++; null }
        search("what is a black hole")
        Thread.sleep(300)
        compose.waitForIdle()
        assertEquals(0, asked)
    }

    @Test fun todayStaysClosedForNewOwners() {
        assertFalse(app.settingsRepo.autoReport.value)
    }

    @Test fun homeEmpty() = open(words = emptyList()) { shot("home-empty") }

    @Test fun boldText() = open(bold = true) {
        shot("bold-home")
        vm.open(Screen.Today)
        shot("bold-today")
        vm.open(Screen.Settings)
        shot("bold-settings")
        vm.open(Screen.Home)
        vm.openSheet(Sheet.ArrangeWords)
        shot("bold-layout")
    }

    @Test fun homeLargeText() = open(fontScale = 1.3f) { shot("home-130") }
    @Test fun homeLargestText() = open(fontScale = 2f) { shot("home-200") }

    @Test fun drawer() = open(words = WORDS.take(4)) {
        compose.onRoot().performTouchInput { swipeUp() }
        shot("drawer")
    }

    @Test fun searchStates() = open {
        search("")
        shot("search-empty")
        compose.onNode(hasSetTextAction()).performTextInput("Ma")
        shot("search-ma")
    }

    @Test fun searchOwnName() = open {
        search("Notes")
        shot("search-notes")
    }

    @Test fun searchPaper() = open(surface = Surface.Paper) {
        search("Ca")
        shot("search-paper")
    }

    @Test fun searchLargestText() = open(fontScale = 2f) {
        search("Ma")
        shot("search-200")
    }

    @Test fun todayMorning() = open(hour = 8, surface = Surface.Paper) {
        vm.open(Screen.Today)
        shot("today-morning-paper")
    }

    @Test fun todayEvening() = open {
        vm.open(Screen.Today)
        shot("today-evening")
        compose.onNodeWithText("Done today", substring = true).performClick()
        shot("today-evening-done")
    }

    @Test fun todayFirstUse() = open(calendar = false, rituals = emptyList()) {
        vm.open(Screen.Today)
        shot("today-first-use")
    }

    @Test fun todayLargestText() = open(fontScale = 2f) {
        vm.open(Screen.Today)
        shot("today-200")
    }

    /** Made-up checks and numbers, a week into the protocol. */
    private fun sampleProtocol() {
        val store = com.lightos.iv.protocol.ProtocolStore.get(app)
        val today = LocalDate.now()
        store.update {
            com.lightos.iv.protocol.ProtocolState(
                startDate = today.minusDays(9).toString(),
                logs = mapOf(
                    today.minusDays(3).toString() to com.lightos.iv.protocol.DayLog(true, true, true, true),
                    today.minusDays(2).toString() to com.lightos.iv.protocol.DayLog(true, false, true, true),
                    today.minusDays(1).toString() to com.lightos.iv.protocol.DayLog(true, true, false, false),
                    today.toString() to com.lightos.iv.protocol.DayLog(fasting = true, meal1 = true),
                ),
                groceryChecks = mapOf("Unsweetened soy milk" to true),
                biomarkers = listOf(
                    com.lightos.iv.protocol.Biomarker("a", today.minusDays(9).toString(), 190.0, 215),
                    com.lightos.iv.protocol.Biomarker("b", today.minusDays(2).toString(), 187.5, null),
                ),
            )
        }
    }

    private fun protocolShots(name: String) {
        sampleProtocol()
        vm.open(Screen.Today)
        compose.onNodeWithText("6-month protocol").performScrollTo()
        shot("$name-today-row")
        compose.onNodeWithText("6-month protocol").performClick()
        shot("$name-1")
        listOf("Movement", "Meals", "Kitchen reset", "Groceries", "Weight and cholesterol", "Six months", "Import").forEachIndexed { i, text ->
            compose.onAllNodesWithText(text).onFirst().performScrollTo()
            shot("$name-${i + 2}")
        }
    }

    @Test fun protocol() = open(hour = 14) { protocolShots("protocol") }

    @Test fun protocolChoices() = open(hour = 14) {
        sampleProtocol()
        vm.open(Screen.Protocol)
        compose.onNodeWithText("Two-minute version").performScrollTo().performClick()
        compose.onNodeWithText("Movement").performScrollTo()
        shot("protocol-two-minute")
        compose.onAllNodesWithText("Swap").onFirst().performScrollTo().performClick()
        compose.onAllNodesWithText("Done").onFirst().performScrollTo()
        shot("protocol-swap")
        compose.onAllNodesWithText("Earlier").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Day 9 of 180").performScrollTo().assertIsDisplayed()
        shot("protocol-yesterday")
    }

    @Test fun protocolFirstDay() = open(hour = 9) {
        com.lightos.iv.protocol.ProtocolStore.get(app).update { com.lightos.iv.protocol.ProtocolState() }
        vm.open(Screen.Protocol)
        shot("protocol-first-day")
        compose.onNodeWithText("Weight and cholesterol").performScrollTo()
        shot("protocol-first-day-numbers")
    }

    @Test fun protocolPaper() = open(hour = 8, surface = Surface.Paper) { protocolShots("protocol-paper") }

    @Test fun protocolLargestText() = open(hour = 20, fontScale = 2f) {
        sampleProtocol()
        vm.open(Screen.Protocol)
        shot("protocol-200")
    }

    @Test fun focus() = open {
        vm.open(Screen.Focus)
        shot("focus")
        // The line under the time moves with it, and only one of its two texts shows at once.
        fun timeTop() = (
            compose.onAllNodesWithText("Ready when you are").fetchSemanticsNodes() +
                compose.onAllNodesWithText("Ends at", substring = true).fetchSemanticsNodes()
            ).single().boundsInRoot.top
        val ready = timeTop()
        vm.startFocus(25)
        shot("focus-running")
        assertEquals("Starting mustn’t move the time", ready, timeTop(), 0.5f)
        vm.stopFocus()
    }

    @Test fun notes() = open {
        vm.open(Screen.Notes)
        shot("notes-empty")
    }

    @Test fun aNoteDraftWaitsUntilItsFinished() = open {
        vm.addNote("", "Water the plants")
        vm.open(Screen.Notes)
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("Call the library")
        // Kept in storage, so it outlasts LightOS being closed by Android.
        val file = app.filesDir.resolve("datastore/lightos_note_draft.preferences_pb")
        compose.waitUntil(5_000) { file.exists() && "Call the library" in file.readText() }

        vm.goHome(instant = true)
        compose.waitForIdle()
        vm.open(Screen.Notes)
        shot("notes-draft")
        compose.onNodeWithText("Call the library").assertIsDisplayed()

        // Another note can't take its place.
        compose.onNodeWithText("Water the plants").performClick()
        compose.onNodeWithText("Call the library").assertIsDisplayed()
        assertEquals("Call the library", vm.noteDraft.text)

        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Water the plants").performClick()
        assertEquals("Water the plants", vm.noteDraft.text)

        // Only opened, not changed, so it isn't waiting next time.
        vm.goHome(instant = true)
        compose.waitForIdle()
        vm.open(Screen.Notes)
        compose.waitForIdle()
        assertEquals("", vm.noteDraft.text)
    }

    @Test fun editingANoteDeletedMeanwhileKeepsTheWriting() = open {
        vm.addNote("", "Old plan")
        vm.open(Screen.Notes)
        compose.waitForIdle()
        compose.onNodeWithText("Old plan").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("New plan")
        vm.deleteNote(vm.notes.value.single().id)
        compose.waitForIdle()
        compose.onNodeWithText("Update").performClick()
        compose.waitForIdle()
        assertEquals(listOf("New plan"), vm.notes.value.map { it.body })
    }

    @Test fun deletingANoteAsksFirst() = open {
        vm.addNote("", "Water the plants")
        vm.open(Screen.Notes)
        compose.waitForIdle()
        compose.onNodeWithText("Water the plants").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("Water the plants on Friday")
        compose.onNodeWithText("Delete").performClick()
        vm.warn("The export didn’t finish. Don’t rely on that file.")
        shot("confirm-delete-note")
        val caution = compose.onNodeWithText("This can’t be undone. Any unsaved changes will be lost too.")
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val message = compose.onNodeWithText("The export", substring = true).fetchSemanticsNode().boundsInRoot
        assertFalse("A message covers the warning", message.overlaps(caution))
        val title = compose.onNodeWithText("Delete this note?").fetchSemanticsNode().boundsInRoot
        assertTrue(message.bottom <= title.top)
        compose.onAllNodesWithText("Cancel").onLast().performClick()
        compose.waitForIdle()
        assertEquals(1, vm.notes.value.size)
        assertEquals("Water the plants on Friday", vm.noteDraft.text)

        compose.onNodeWithText("Delete").performClick()
        // The next question waits a moment after the last.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        compose.waitForIdle()
        compose.onNodeWithText("Delete note").performClick()
        compose.waitForIdle()
        assertEquals(0, vm.notes.value.size)
        assertEquals("", vm.noteDraft.text)
    }

    @Test fun removingARitualAsksFirst() = open {
        vm.openSheet(Sheet.RitualMenu(1))
        compose.waitForIdle()
        compose.onNodeWithText("Remove ritual").performClick()
        shot("confirm-remove-ritual")
        assertEquals(3, vm.rituals.value.size)
        compose.onAllNodesWithText("Remove ritual").onLast().performClick()
        compose.waitForIdle()
        assertEquals(listOf(2L, 3L), vm.rituals.value.map { it.id })
        assertNull(vm.sheet.value)
    }

    @Test fun unfinishedFormsWait() = open {
        vm.openSheet(Sheet.EditRitual(null))
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("Open the window")
        vm.onHidden()
        compose.waitForIdle()
        assertNull("It never reopens by itself", vm.sheet.value)
        vm.openSheet(Sheet.EditRitual(null))
        compose.waitForIdle()
        compose.onNodeWithText("Open the window").assertIsDisplayed()
        // Another ritual has its own.
        assertEquals(setOf(FormDrafts.NEW_RITUAL), vm.forms.rituals.keys)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(FormDrafts(), vm.forms)
    }

    @Test fun anUnsavedKeyIsNeverStored() = open {
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onNodeWithText("Set up").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction())[1].performScrollTo().performTextReplacement("made-up-model")
        compose.onAllNodes(hasSetTextAction())[2].performScrollTo().performTextInput("made-up-key")
        val file = app.filesDir.resolve("datastore/lightos_form_drafts.preferences_pb")
        compose.waitUntil(5_000) { file.exists() && "made-up-model" in file.readText() }
        assertFalse("made-up-key" in file.readText())
        assertEquals("made-up-key", vm.keyDraft)
        compose.onNodeWithText("Save assistant").performScrollTo()
        shot("settings-assistant-unsaved")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertNull(vm.keyDraft)
        assertNull(vm.forms.assistant)
    }

    @Test fun aCalendarThatCantBeReadIsNotAnEmptyDay() = open {
        FakeCalendar.broken = true
        vm.open(Screen.Today)
        shot("today-unreadable")
        compose.onNodeWithText("Your calendar couldn’t be read.").assertIsDisplayed()
        compose.onAllNodesWithText("Nothing scheduled", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("nothing", substring = true).assertCountEquals(0)
        FakeCalendar.broken = false
        compose.onNodeWithText("Your calendar couldn’t be read.").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Still ahead").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun deniedAccessLeadsToPhoneSettings() = open(calendar = false) {
        vm.onPermission(Manifest.permission.READ_CALENDAR, false)
        vm.open(Screen.Today)
        shot("today-denied")
        compose.onNodeWithText("Open settings").assertIsDisplayed()
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onNodeWithText("Open settings").performScrollTo()
        shot("settings-denied")
        forgetStarted()
        compose.onNodeWithText("Open settings").performClick()
        assertEquals(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            shadowOf(app).nextStartedActivity.action,
        )
        vm.onPermission(Manifest.permission.READ_CALENDAR, true)
        assertFalse(Manifest.permission.READ_CALENDAR in vm.refused.value)
    }

    @Test fun theHomeTimePausesFirstToo() = open {
        val clock = ComponentName("test.clock", "test.clock.Main")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(clock)
            addIntentFilterForActivity(
                clock,
                IntentFilter(AlarmClock.ACTION_SHOW_ALARMS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
        vm.setPaused("test.clock", true)
        forgetStarted()
        vm.openAlarms()
        assertEquals("Clock", vm.pause.value?.name)
        assertNull(shadowOf(app).nextStartedActivity)
    }

    @Test fun messagesStayClearOfSearch() = open {
        search("ma")
        vm.warn("Couldn’t connect. Check your internet and try again.")
        shot("message-search")
        val message = compose.onNodeWithText("Couldn’t connect", substring = true).fetchSemanticsNode().boundsInRoot
        val best = compose.onAllNodesWithText("Maps").onLast().fetchSemanticsNode().boundsInRoot
        assertTrue("$message over $best", message.bottom <= best.top)
    }

    @Test fun messagesOnEverySurface() = open {
        Surface.entries.forEach {
            vm.setSurface(it)
            vm.open(Screen.Settings)
            vm.warn("The export didn’t finish. Don’t rely on that file.")
            shot("message-${it.key}")
        }
    }

    @Test fun arrangingFromSettingsShowsHome() = open {
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onNodeWithText("Arrange words").performScrollTo().performClick()
        shot("arrange-from-settings")
        assertEquals(Screen.Home, vm.screen.value)
        compose.onNodeWithText("Messages").assertIsDisplayed()
        vm.setHomeAlign(HomeAlign.Left)
        vm.setHomePlacement(HomePlacement.Top)
        shot("arrange-left-top")
    }

    @Test fun theAssistantReadsWhatThePhoneCant() = open {
        vm.setAgentConfig(AgentConfig(model = "made-up-model", apiKey = "made-up-key"))
        waitFor { vm.agentConfig.value.isReady }
        vm.fetchReadable = { null }
        val asked = mutableListOf<Boolean>()
        vm.askClaudeToRead = { _, url, title, elsewhere ->
            asked += elsewhere
            if (!elsewhere) {
                null
            } else {
                ReadablePage(
                    url, "Riverton’s bridge opens", "Other coverage", null,
                    listOf(
                        ReadablePage.Block.Para("The made-up town of Riverton opened its new bridge on Monday, ten years after work began."),
                        ReadablePage.Block.Para("Both papers say the old ferry stops at the end of the month."),
                    ),
                    ReadablePage.Teller.Elsewhere,
                    listOf(ReadablePage.Source("Bridge opens in Riverton", "https://example.org/bridge")),
                )
            }
        }
        vm.read("https://example.com/paywalled", "Bridge opens")
        waitFor { vm.reading.value is Reading.Failed }
        // The phone tried, then the assistant; looking elsewhere waits for the owner.
        assertEquals(listOf(false), asked)
        shot("reader-elsewhere-offer")
        compose.onNodeWithText("Find this story elsewhere").performClick()
        waitFor { vm.reading.value is Reading.Ready }
        assertEquals(listOf(false, true), asked)
        compose.waitForIdle()
        shot("reader-elsewhere")
        compose.onNodeWithText("Told by the assistant, from other coverage").assertIsDisplayed()
        // A source opens as words too.
        vm.fetchReadable = { url -> ReadablePage(url, "Bridge opens in Riverton", "example.org", null, listOf(ReadablePage.Block.Para("Opened on Monday."))) }
        compose.onNodeWithText("Bridge opens in Riverton").performScrollTo().performClick()
        waitFor { (vm.reading.value as? Reading.Ready)?.url == "https://example.org/bridge" }
        vm.closeReading()
    }

    @Config(qualifiers = "w360dp-h640dp-320dpi")
    @Test fun arrangingOnASmallPhone() = open {
        vm.setHomeAlign(HomeAlign.Right)
        vm.setHomePlacement(HomePlacement.Lower)
        vm.openSheet(Sheet.ArrangeWords)
        shot("small-arrange")
    }

    @Test fun settingsReady() = open {
        vm.setAgentConfig(AgentConfig(model = "made-up-model", apiKey = "made-up-key"))
        // There's no secure storage here, so it says so, and that stays until dismissed.
        waitFor { vm.whisper.value?.stays == true }
        compose.waitForIdle()
        compose.onNodeWithText("Dismiss").performClick()
        compose.waitForIdle()
        assertNull(vm.whisper.value)
        vm.addNote("", "Water the plants")
        listOf("test.maps", "test.youtube", "test.gone").forEach { vm.setPaused(it, true) }
        vm.open(Screen.Settings)
        shot("settings-ready-1")
        compose.onNodeWithText("3 apps").performScrollTo()
        compose.onNodeWithText("Edit").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Turn off assistant").performScrollTo()
        shot("settings-ready-2")
        compose.onNodeWithText("Turn off assistant").performClick()
        shot("confirm-turn-off")
        compose.onNodeWithText("Turn off").performClick()
        waitFor { !vm.agentConfig.value.isReady }
        assertEquals("", vm.agentConfig.value.apiKey)
        assertEquals("made-up-model", vm.agentConfig.value.model)
        compose.onNodeWithText("Version").performScrollTo()
        shot("settings-ready-3")
    }

    @Test fun pausedAppsCanBeReviewed() = open {
        vm.openSheet(Sheet.PausedApps)
        shot("paused-none")
        vm.closeSheet()
        compose.waitForIdle()
        listOf("test.youtube", "test.maps", "test.gone").forEach { vm.setPaused(it, true) }
        vm.openSheet(Sheet.PausedApps)
        shot("paused-apps")
        compose.onNodeWithText("YouTube").performClick()
        compose.waitForIdle()
        assertFalse("test.youtube" in vm.paused.value)
        compose.onNodeWithText("YouTube").assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertEquals(setOf("test.maps"), vm.paused.value)
    }

    @Test fun gesturesGuide() = open {
        vm.openSheet(Sheet.Gestures)
        shot("sheet-gestures")
    }

    @Test fun aFullHomeSaysSoFirst() = open(words = List(21) { HomeSlot.App("Word ${it + 1}", "test.phone", "Main") }) {
        vm.openSheet(Sheet.HomeMenu)
        shot("home-full")
        compose.onNodeWithText("Home is full. Remove a word first.").assertIsDisplayed()
    }

    @Test fun savingTheAssistantSaysWhatsMissing() = open {
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onNodeWithText("Set up").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Save assistant").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Add an API key. It can only be blank for a server on this phone.").performScrollTo()
        shot("settings-assistant-missing")
        assertFalse(vm.agentConfig.value.isReady)
    }

    @Test fun settingsOnPaper() = open(surface = Surface.Paper) {
        vm.open(Screen.Settings)
        shot("settings-paper")
    }

    /** Collects what's felt while [body] runs. */
    private fun felt(body: () -> Unit): List<Feel> {
        val all = mutableListOf<Feel>()
        val job = CoroutineScope(Dispatchers.Unconfined).launch { vm.feels.collect { all += it } }
        body()
        job.cancel()
        return all
    }

    @Test fun whatIsFeltFollowsTheResult() = open {
        // Unless asked, Robolectric opens even what isn't there.
        shadowOf(app).checkActivities(true)
        assertEquals("No clock app", listOf(Feel.Reject), felt { vm.openAlarms() })
        shadowOf(app).checkActivities(false)
        assertEquals(listOf(Feel.Commit), felt { vm.openAppSettings() })
        assertEquals("A LightOS tool", emptyList<Feel>(), felt { vm.openTool(ToolId.Focus) })
        assertEquals("Done, then undone", listOf(Feel.Commit), felt { vm.toggleRitual(3); vm.toggleRitual(3) })
        assertEquals(listOf(Feel.Commit), felt { vm.addNote("", "Water the plants") })

        val clock = ComponentName("test.clock", "test.clock.Main")
        shadowOf(app.packageManager).apply {
            addActivityIfNotPresent(clock)
            addIntentFilterForActivity(
                clock,
                IntentFilter(AlarmClock.ACTION_SHOW_ALARMS).apply { addCategory(Intent.CATEGORY_DEFAULT) },
            )
        }
        vm.setPaused("test.clock", true)
        assertEquals("Asking first", emptyList<Feel>(), felt { vm.openAlarms() })
        assertEquals("Then opening", listOf(Feel.Commit), felt { vm.openPaused(vm.pause.value!!) })
    }

    @Test fun aWordMovesWhereItCanBeSeen() = open {
        vm.openSheet(Sheet.Word(6))
        shot("sheet-word-before")
        compose.onNodeWithText("Word 7 of 9 · Page 1").assertIsDisplayed()
        val before = compose.onNodeWithText("Move down").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Move down").performClick()
        shot("sheet-word-moved")
        compose.onNodeWithText("Word 8 of 9 · Page 2").assertIsDisplayed()
        assertEquals("Its row stays put", before, compose.onNodeWithText("Move down").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText("Move down").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Word 9 of 9 · Page 2").assertIsDisplayed()
        compose.onNodeWithText("Move down").assertIsNotEnabled()
        assertEquals("Calendar", vm.slots.value.last().label)
        vm.closeSheet()
        shot("home-page-2")
    }

    @Test fun aFinishedFocusIsNeverLate() = open {
        val end = System.currentTimeMillis() - 2 * 60 * 60_000L
        app.settingsRepo.setFocusEndsAt(end)
        app.focus.refresh()
        waitFor { vm.focus.value.finishedAt == end }
        assertNull("It isn’t said hours later", vm.whisper.value)
        vm.open(Screen.Focus)
        shot("focus-finished")
        compose.onNodeWithText("Finished at", substring = true).assertIsDisplayed()
        vm.goHome(instant = true)
        compose.waitForIdle()
        assertEquals("Forgotten once seen", 0L, vm.focus.value.finishedAt)

        app.settingsRepo.setFocusEndsAt(System.currentTimeMillis() - 1_000L)
        app.focus.refresh()
        waitFor { vm.whisper.value != null }
        assertEquals("Focus finished", vm.whisper.value?.text)
    }

    @Test fun ritualPartWay() = open(hour = 14) {
        vm.open(Screen.Today)
        shot("today-afternoon")
        compose.onNodeWithText("Stretch").performScrollTo()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Stretch").performClick()
        compose.mainClock.advanceTimeBy(90)
        compose.onRoot().captureRoboImage("${System.getProperty("screens.dir")}/ritual-part-way.png")
        compose.mainClock.autoAdvance = true
        shot("ritual-done")
    }

    /** Room Android takes for its bars, which Robolectric leaves out. */
    private fun withBars(scenario: ActivityScenario<MainActivity>) = scenario.onActivity { activity ->
        val px = activity.resources.displayMetrics.density
        val bars = WindowInsets.Builder()
            .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, (24 * px).toInt(), 0, 0))
            .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, (48 * px).toInt()))
            .build()
        activity.window.decorView.dispatchApplyWindowInsets(bars)
    }

    /** Every word on this page can be tapped, and none is under Search. */
    private fun assertWordsFit(name: String) {
        compose.waitForIdle()
        val density = app.resources.displayMetrics.density
        val bottom = compose.onAllNodesWithContentDescription("Search or ask").onFirst().fetchSemanticsNode().boundsInRoot.top
        val perPage = vm.wordsPerPage.value
        vm.slots.value.take(perPage).forEach { word ->
            val box = compose.onAllNodesWithText(word.label).onFirst().fetchSemanticsNode().boundsInRoot
            assertTrue("$name: ${word.label} is ${box.height / density}dp tall", box.height >= 44 * density - 1)
            assertTrue("$name: ${word.label} ends at ${box.bottom}, Search starts at $bottom", box.bottom <= bottom + 1)
        }
    }

    @Config(qualifiers = "w360dp-h640dp-320dpi")
    @Test fun smallPhoneWithBarsAndFocus() = open(bars = true) {
        val before = vm.wordsPerPage.value
        shot("small-bars")
        assertWordsFit("bars")
        vm.startFocus(25)
        vm.dismissWhisper()
        shot("small-bars-focus")
        assertWordsFit("focus")
        assertEquals("Starting Focus moves no word’s page", before, vm.wordsPerPage.value)
        vm.stopFocus()
    }

    @Config(qualifiers = "w360dp-h640dp-320dpi")
    @Test fun smallPhoneWithBarsAndLargestText() = open(bars = true, fontScale = 2f) {
        shot("small-bars-200")
        assertWordsFit("200%")
        vm.startFocus(25)
        vm.dismissWhisper()
        shot("small-bars-200-focus")
        assertWordsFit("200% and focus")
        vm.stopFocus()
    }

    private val everyLetter = ('A'..'Z').map { AppEntry("$it app", "test.letter$it", "Main") } +
        AppEntry("2FAS", "test.2fas", "Main")

    @Config(qualifiers = "w360dp-h640dp-320dpi")
    @Test fun edgeLettersFitAtTheLargestText() = open(fontScale = 2f, apps = everyLetter) { edge("small-edge-200") }

    @Config(qualifiers = "w360dp-h640dp-320dpi")
    @Test fun edgeLettersFit() = open(apps = everyLetter) { edge("small-edge") }

    private fun edge(name: String) {
        // Rest a thumb on the edge, then lift it: the names stay.
        compose.onNodeWithContentDescription("All apps").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("${System.getProperty("screens.dir")}/$name-held.png")
        compose.onNodeWithContentDescription("All apps").performTouchInput { up() }
        shot("$name-open")
    }

    @Test fun theOtherEdgeBringsUpTheLettersToo() = open(apps = everyLetter) {
        fun names() = everyLetter.sumOf { compose.onAllNodesWithText(it.name).fetchSemanticsNodes().size }
        val resting = names()
        // The rail is on the right; the left edge is another place to start, for the other hand,
        // and the letters and names still show on the right.
        compose.onRoot().performTouchInput {
            val start = Offset(4f, height * 0.5f)
            down(start)
            moveTo(start + Offset(0f, 140f))
        }
        compose.mainClock.advanceTimeBy(300)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("${System.getProperty("screens.dir")}/edge-left-held.png")
        compose.onRoot().performTouchInput { up() }
        compose.waitForIdle()
        assertTrue("letting go on the left keeps the names", names() > resting)
        shot("edge-left-open")
    }

    @Test fun tappingTheTopOpensToday() = open {
        // Away from the date, so it's the row itself that answers.
        compose.onAllNodesWithContentDescription("Today").onFirst().performTouchInput { click(Offset(width - 4f, 4f)) }
        compose.waitForIdle()
        assertEquals(Screen.Today, vm.screen.value)
    }

    @Test fun aBrushOfTheEdgeLeavesHomeAlone() = open {
        val brush = compose.onNodeWithContentDescription("All apps")
        val before = APPS.sumOf { compose.onAllNodesWithText(it.name).fetchSemanticsNodes().size }
        brush.performTouchInput { down(center); advanceEventTime(40); up() }
        compose.waitForIdle()
        // Home's own words only: the names under a letter would add to these.
        fun names() = APPS.sumOf { compose.onAllNodesWithText(it.name).fetchSemanticsNodes().size }
        val resting = names()
        assertEquals(before, resting)
        brush.performTouchInput { down(center); moveBy(Offset(-200f, 10f)); up() }
        shot("edge-brushed")
        assertEquals(resting, names())
        // A deliberate touch does bring them up, so this can tell the difference.
        brush.performTouchInput { down(center); moveBy(Offset(0f, 140f)); up() }
        compose.waitForIdle()
        assertTrue(names() > resting)
    }

    @Test fun drawerLargestText() = open(fontScale = 2f, apps = everyLetter) {
        compose.onNodeWithContentDescription("All apps").performSemanticsAction(SemanticsActions.OnClick)
        shot("drawer-200")
    }

    @Test fun searchDescriptionsAreNeverCut() = open(fontScale = 2f) {
        search("call 555 013 4000")
        shot("search-call-200")
        compose.onNode(hasSetTextAction()).performTextReplacement(
            "note Ask the library whether the reading room stays open late on the first Thursday of each month"
        )
        shot("search-note-200")
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    @Test fun nothingMatchesWhenAddingAWord() = open {
        vm.openSheet(Sheet.PickSlot(null))
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("zzqx")
        shot("sheet-pick-none")
        compose.onNodeWithText("No app or tool matches “zzqx”. Try the full name.").assertIsDisplayed()
    }

    @Test fun theDateIsEasyToTap() = open {
        val density = app.resources.displayMetrics.density
        val date = compose.onAllNodesWithText(LocalDate.now().month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US), substring = true).onFirst()
        // Measured at rest: home recedes once Today opens.
        assertTrue(date.fetchSemanticsNode().boundsInRoot.height >= 47 * density)
        // Just under the words, where there used to be nothing to tap.
        compose.onRoot().performTouchInput {
            val box = date.fetchSemanticsNode().boundsInRoot
            click(Offset(box.center.x, box.bottom - 2 * density))
        }
        compose.waitForIdle()
        assertEquals(Screen.Today, vm.screen.value)
    }

    /** Puts a conversation there without asking any service. */
    private fun converse(vararg turns: Pair<AgentEvent.Kind, String>, thinking: Boolean = false) {
        fun <T> set(name: String, value: T) {
            @Suppress("UNCHECKED_CAST")
            val flow = vm.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(vm) as MutableStateFlow<T>
            flow.value = value
        }
        set("_events", turns.map { AgentEvent(it.first, it.second) })
        set("_thinking", thinking)
    }

    @Test fun conversation() = open {
        val asked = AgentEvent.Kind.Question to "Open Maps, then start a 20-minute focus."
        converse(
            asked,
            AgentEvent.Kind.Note to "I’ll do those in order.",
            AgentEvent.Kind.Tool to "Opening Maps",
            AgentEvent.Kind.Tool to "Setting Focus for 20 minutes",
            thinking = true,
        )
        vm.openCommand()
        shot("assistant-working")
        // Stop and Start over share the thumb's place, one at a time: a late Stop can't clear.
        compose.onAllNodesWithText("Start over").assertCountEquals(0)
        val stop = compose.onNodeWithText("Stop").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Stop").performClick()
        shot("assistant-stopped")
        compose.onAllNodesWithText("Stop").assertCountEquals(0)
        assertTrue("By the field", compose.onNodeWithText("Start over").fetchSemanticsNode().boundsInRoot.top >= stop.top - 1)
        assertEquals("Stopped. You can ask again.", vm.events.value.last().text)

        converse(asked, AgentEvent.Kind.Answer to "Maps is open, and your 20-minute focus has started.")
        shot("assistant-answered")
        compose.onNodeWithText("Start over").performClick()
        shot("confirm-start-over")
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(2, vm.events.value.size)

        converse(asked, AgentEvent.Kind.Error to AgentErrors.message(LlmException(401)))
        shot("assistant-error")
    }

    @Test fun startingOverAsksOnlyWhenThereIsAConversation() = open {
        var opened = false
        vm.startOver { opened = true }
        waitFor { opened }
        assertNull(vm.confirm.value)
    }

    private fun ask(question: Confirmation?): kotlinx.coroutines.Job {
        val q = checkNotNull(question)
        return CoroutineScope(Dispatchers.Main.immediate).launch {
            vm.confirm(ConfirmRequest(q.title, q.body, q.verb, q.caution))
        }
    }

    @Test fun callConfirmation() = open {
        val asking = ask(MakeDirectCallTool().confirmation(buildJsonObject { put("number", "5550134") }))
        shot("confirm-call")
        compose.onNodeWithText("Call 555 0134?").assertIsDisplayed()
        asking.cancel()
    }

    @Test fun textConfirmationAtTheLargestText() = open(fontScale = 2f) {
        val asking = ask(
            SendSmsTool().confirmation(
                buildJsonObject {
                    put("number", "5550134")
                    put("body", "Running about ten minutes late. Please start without me, and save me a seat by the window.")
                },
            ),
        )
        shot("confirm-text-200")
        compose.onNodeWithText("Send").assertIsDisplayed()
        compose.onNodeWithText(PhoneText.UNCHECKED).assertIsDisplayed()
        asking.cancel()
    }

    @Test fun aRaisedColonMovesNothing() = open {
        val density = app.resources.displayMetrics.density
        val time = homeTime().fetchSemanticsNode().boundsInRoot
        // Public Sans needs more than the 64 asked for. A shifted colon made it 78.
        assertEquals("The clock's line", 71f, time.height / density, 1f)
        assertEquals("Its top margin", 24f, time.top / density, 1f)
    }

    private fun homeTime() = compose.onAllNodes(
        SemanticsMatcher("is the time") { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { TIME.matches(it.text) }
        },
    ).onFirst()

    /** What's hidden in [com.lightos.iv.design.TimeText] must leave no mark: it once drew in black. */
    @Test fun theClockIsDrawnOnlyOnce() = open {
        // OLED's own ground is black, so there it can only be seen.
        Surface.entries.filter { it != Surface.Oled }.forEach { surface ->
            vm.setSurface(surface)
            compose.waitForIdle()
            Thread.sleep(300)
            compose.waitForIdle()
            val file = java.io.File("${System.getProperty("screens.dir")}/clock-${surface.key}.png")
            compose.onRoot().captureRoboImage(file.path)
            val box = homeTime().fetchSemanticsNode().boundsInRoot
            val image = android.graphics.BitmapFactory.decodeFile(file.path)
            assertTrue("No picture at ${file.path}", image != null)
            // Every ground, every ink and Glass's soft shadows are lighter than this.
            var dark = 0
            for (y in 0 until box.bottom.toInt()) for (x in box.left.toInt() until box.right.toInt()) {
                // Glass is see-through, so it's judged over a white wallpaper.
                val pixel = image.getPixel(x, y)
                val alpha = pixel ushr 24
                val seen = (pixel and 0xFF) * alpha / 255 + 255 - alpha
                if (seen < 0x0C) dark++
            }
            assertEquals("${surface.label}: black in the clock", 0, dark)
        }
    }

    @Test fun ringsSitBesideTheirNames() = open(fontScale = 2f, rituals = sampleRituals().takeLast(1)) {
        vm.open(Screen.Today)
        compose.waitForIdle()
        compose.onNodeWithText("Stretch").performScrollTo()
        shot("ritual-ring-200")
    }

    @Test fun dotsStayBesideTheWords() = open {
        HomePlacement.entries.forEach { place ->
            vm.setHomePlacement(place)
            compose.waitForIdle()
            val words = vm.slots.value.take(7).map {
                compose.onAllNodesWithText(it.label).onFirst().fetchSemanticsNode().boundsInRoot
            }
            val middle = (words.first().top + words.last().bottom) / 2
            val dots = compose.onNodeWithContentDescription("Page 1 of 2").fetchSemanticsNode().boundsInRoot
            assertEquals(place.label, middle, dots.center.y, 2f * app.resources.displayMetrics.density)
            shot("home-${place.key}")
        }
    }

    @Test fun everyAlignment() = open {
        HomeAlign.entries.forEach {
            vm.setHomeAlign(it)
            vm.startFocus(25)
            vm.dismissWhisper()
            shot("home-align-${it.key}")
        }
        vm.stopFocus()
    }

    @Test fun homeNeverAsksForAWordTooSoon() = open(words = emptyList()) {
        compose.onNodeWithText("Choose your first word").assertIsDisplayed()
        @Suppress("UNCHECKED_CAST")
        val slots = app.settingsRepo.javaClass.getDeclaredField("_slots").apply { isAccessible = true }
            .get(app.settingsRepo) as MutableStateFlow<List<HomeSlot>?>
        slots.value = null
        shot("home-not-known-yet")
        compose.onAllNodesWithText("Choose your first word").assertCountEquals(0)
    }

    @Test fun todayOpensByItself() = open {
        vm.setAutoReport(true)
        vm.onShown()
        vm.onReady()
        shot("today-by-itself")
        compose.onNodeWithText("Continue").assertIsDisplayed()
    }

    @Test fun everyFocusLength() = open {
        vm.open(Screen.Focus)
        compose.waitForIdle()
        listOf("15", "45", "60").forEach {
            compose.onNodeWithText(it).performClick()
            shot("focus-$it")
        }
    }

    @Test fun sheetsOnEverySurface() = open {
        Surface.entries.forEach {
            vm.setSurface(it)
            vm.openSheet(Sheet.HomeMenu)
            shot("sheet-home-${it.key}")
        }
    }

    @Test fun drawerAndSettingsOnGlass() = open(surface = Surface.Glass) {
        vm.open(Screen.Settings)
        shot("settings-glass")
        vm.goHome(instant = true)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("All apps").performSemanticsAction(SemanticsActions.OnClick)
        shot("drawer-glass")
    }

    @Test fun usingClaudeClearsAnotherServicesKey() = open {
        vm.setAgentConfig(AgentConfig("https://api.openai.com/v1", "made-up-model", "made-up-key"))
        waitFor { vm.whisper.value?.stays == true }
        vm.dismissWhisper()
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onNodeWithText("Edit").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Use Claude").performScrollTo()
        shot("settings-use-claude")
        compose.onNodeWithText("Use Claude").performClick()
        compose.waitForIdle()
        assertEquals("", vm.keyDraft)
        compose.onNodeWithText("Save assistant").performScrollTo()
        shot("settings-claude")
        compose.onNodeWithText("Save assistant").performClick()
        compose.waitForIdle()
        assertEquals("Not saved without a Claude key", "made-up-key", vm.agentConfig.value.apiKey)
        assertFalse(vm.agentConfig.value.isClaude)
    }

    @Test fun weatherAsksForYourPlaceOnce() = open(apps = APPS.filter { it.name != "Weather" }) {
        var asked: Lookup? = null
        vm.findAnswer = { asked = it; Answer("Portland, Maine, United States", "41°F now, clear.", "Open-Meteo", "https://open-meteo.com/") }
        search("weather")
        shot("search-weather-first")
        compose.onNodeWithText("Choose your place first").performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("Portland, Maine")
        shot("sheet-weather-place")
        compose.onNodeWithText("Save").performClick()
        waitFor { vm.answer.value?.answer != null }
        shot("answer-weather-place")
        assertEquals(Lookup.Weather("Portland, Maine"), asked)
        assertEquals("Portland, Maine", vm.weatherPlace.value)
        assertNull(vm.forms.weatherPlace)
        vm.closeCommand()
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onNodeWithText("Weather place").performScrollTo()
        shot("settings-weather-place")
        compose.onNodeWithText("Weather place").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Clear").performClick()
        compose.waitForIdle()
        assertNull(vm.weatherPlace.value)
    }

    /** Home's own search icon, not the drawer's. */
    private fun icon() = compose.onAllNodesWithContentDescription("Search or ask").onFirst()

    @Test fun everySearchLook() = open {
        fun places() = vm.slots.value.take(7).map { word ->
            compose.onAllNodesWithText(word.label).onFirst().fetchSemanticsNode().boundsInRoot
        }
        compose.waitForIdle()
        val before = places()
        (SearchStyle.entries.toList<SearchStyle?>() + listOf(null)).forEach {
            vm.setSearchStyle(it)
            shot("look-${it?.key ?: "hidden"}")
            assertEquals("Words never move: $it", before, places())
        }
        vm.setSearchStyle(SearchStyle.SmallBar)
        vm.setHomeAlign(HomeAlign.Left)
        shot("look-small-bar-left")
    }

    @Test fun searchBarOnEverySurface() = open {
        vm.setSearchStyle(SearchStyle.Bar)
        Surface.entries.forEach {
            vm.setSurface(it)
            shot("look-bar-${it.key}")
        }
        vm.setSearchStyle(SearchStyle.Icon)
        vm.setSurface(Surface.Paper)
        shot("look-icon-paper")
    }

    @Test fun searchBarAtTheLargestText() = open(fontScale = 2f) {
        vm.setSearchStyle(SearchStyle.Bar)
        shot("look-bar-200")
        assertWordsFit("bar at 200%")
        vm.setSearchStyle(SearchStyle.SmallBar)
        shot("look-small-bar-200")
        assertWordsFit("small bar at 200%")
        vm.openSheet(Sheet.SearchLook)
        shot("sheet-search-200")
    }

    @Test fun searchLooksTheSameInTheDrawer() = open {
        vm.setSearchStyle(SearchStyle.Bar)
        compose.onNodeWithContentDescription("All apps").performSemanticsAction(SemanticsActions.OnClick)
        shot("drawer-bar")
        vm.setSearchStyle(SearchStyle.Icon)
        vm.setSearchSpot(SearchSpot(x = 0f, up = 40f))
        shot("drawer-icon")
    }

    @Test fun choosingHowSearchLooks() = open {
        vm.open(Screen.Settings)
        compose.waitForIdle()
        compose.onNodeWithText("How it looks at the bottom of home").performScrollTo().performClick()
        shot("sheet-search")
        option("Text").assertIsSelected()
        option("Icon").performClick()
        compose.waitForIdle()
        assertEquals(SearchStyle.Icon, vm.homeLayout.value.searchStyle)
        option("Center").assertIsSelected()
        shot("sheet-search-icon")
        option("Right").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(SearchSpot(x = 1f), vm.homeLayout.value.searchSpot)
        option("Hidden").performScrollTo().performClick()
        shot("sheet-search-hidden")
        assertEquals(false, vm.homeLayout.value.showSearch)
    }

    private fun option(label: String) = compose.onNode(
        hasText(label, substring = false) and
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
    )

    @Test fun theSearchIconMovesOnlyOnceHeld() = open {
        vm.setSearchStyle(SearchStyle.Icon)
        compose.waitForIdle()
        val start = icon().fetchSemanticsNode().boundsInRoot
        val lowest = compose.onAllNodesWithText(vm.slots.value[6].label).onFirst().fetchSemanticsNode().boundsInRoot

        icon().performTouchInput { down(center); advanceEventTime(800); up() }
        compose.waitForIdle()
        assertEquals("A hold alone doesn't search", false, vm.commandOpen.value)
        assertEquals(SearchSpot(), vm.homeLayout.value.searchSpot)

        icon().performTouchInput {
            down(center)
            advanceEventTime(800)
            repeat(5) { moveBy(Offset(-50f, -20f)) }
            up()
        }
        compose.waitForIdle()
        val moved = icon().fetchSemanticsNode().boundsInRoot
        assertEquals("It stays with the finger", -250f, moved.left - start.left, 12f)
        assertEquals(-100f, moved.top - start.top, 12f)
        assertEquals(false, vm.commandOpen.value)
        shot("look-icon-moved")

        icon().performTouchInput {
            down(center)
            advanceEventTime(800)
            repeat(10) { moveBy(Offset(0f, -150f)) }
            up()
        }
        compose.waitForIdle()
        val high = icon().fetchSemanticsNode().boundsInRoot
        assertTrue("Below the words: ${high.top}, ${lowest.bottom}", high.top >= lowest.bottom - 1)
        shot("look-icon-highest")

        val left = vm.homeLayout.value.searchSpot
        vm.setSearchSpot(SearchSpot())
        compose.waitForIdle()
        assertTrue(left != vm.homeLayout.value.searchSpot)
        icon().performTouchInput { swipeUp(startY = centerY, endY = centerY - 500f, durationMillis = 150) }
        compose.waitForIdle()
        assertEquals("A swipe is home's", SearchSpot(), vm.homeLayout.value.searchSpot)
        assertEquals(false, vm.commandOpen.value)
        shot("look-icon-after-swipe")

        icon().performClick()
        compose.waitForIdle()
        assertEquals("A tap searches", true, vm.commandOpen.value)
    }

    @Config(qualifiers = "w360dp-h640dp-320dpi")
    @Test fun theSearchIconOnASmallPhone() = open(bars = true) {
        vm.setSearchStyle(SearchStyle.Icon)
        vm.setSearchSpot(SearchSpot(x = 1f, up = 300f))
        shot("small-look-icon")
        fun clear() {
            compose.waitForIdle()
            val word = vm.slots.value[vm.wordsPerPage.value - 1]
            val bottom = compose.onAllNodesWithText(word.label).onFirst().fetchSemanticsNode().boundsInRoot.bottom
            assertTrue("Below the words", icon().fetchSemanticsNode().boundsInRoot.top >= bottom - 1)
        }
        clear()
        vm.startFocus(25)
        vm.dismissWhisper()
        clear()
        assertEquals("Kept as it was put", 300f, vm.homeLayout.value.searchSpot.up)
        vm.stopFocus()
    }

    @Test fun searchingTheWebGoesStraightToTheResults() = open {
        val asked = "Did Arsenal win? 2 & 1"
        search(asked)
        while (shadowOf(app).nextStartedActivity != null) Unit
        compose.onNodeWithText("Search the web").performClick()
        compose.waitForIdle()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("www.google.com", opened.data?.host)
        assertEquals("/search", opened.data?.path)
        assertEquals("All of it, unchanged", asked, opened.data?.getQueryParameter("q"))
        assertNull("Once", shadowOf(app).nextStartedActivity)

        // The assistant opens it the same way. Being asked first isn't a failure to get around.
        val tried = mutableListOf<Intent>()
        assertEquals(false, WebSearch.open(asked) { tried += it; false })
        assertEquals(listOf(Intent.ACTION_VIEW), tried.map { it.action })
        tried.clear()
        assertEquals(true, WebSearch.open(asked) { tried += it; if (tried.size == 1) error("No browser"); true })
        assertEquals(listOf(Intent.ACTION_VIEW, Intent.ACTION_WEB_SEARCH), tried.map { it.action })
        assertEquals(asked, tried.last().getStringExtra("query"))
    }

    @Test fun homeComesFirstInSearch() = open(words = listOf(HomeSlot.App("Camera", "test.camera", "Main"))) {
        search("c")
        shot("search-home-first")
        // Rows stack up from the field, so the best one is lowest.
        // Home and the closed app list hold these names too, always higher up or off screen.
        fun top(name: String): Float {
            val all = compose.onAllNodesWithText(name)
            return all.fetchSemanticsNodes().indices
                .filter { i -> runCatching { all[i].assertIsDisplayed() }.isSuccess }
                .maxOf { i -> all[i].fetchSemanticsNode().boundsInRoot.top }
        }
        // Two rows only: the home word is the one Enter opens, and the other is a way out.
        assertTrue(top("Camera") > 0f)
        assertEquals(vm.slots.value.first().label, "Camera")
    }

    @Test fun bothCopiesOfAnAppAreToldApart() {
        val work = AppEntry("Gmail", "test.gmail", "Main", userSerial = 10, profileName = "Work Gmail")
        val own = APPS.single { it.name == "Gmail" }
        open(apps = APPS + work, words = listOf(HomeSlot.App.of(own))) {
            vm.openSheet(Sheet.AppMenu(work))
            compose.waitForIdle()
            compose.onNodeWithText("Add to home").performClick()
            compose.waitForIdle()
            assertEquals(listOf(own.userSerial, 10L), vm.slots.value.map { (it as HomeSlot.App).userSerial })
            assertEquals(listOf("Gmail", "Work Gmail"), vm.slots.value.map { it.label })
            shot("home-work")
            // A word saved before 10.16 keeps its name, and says what it opens.
            vm.renameSlot(1, "Gmail")
            vm.openSheet(Sheet.Word(1))
            shot("sheet-word-work")
            compose.onNodeWithText("Opens Work Gmail").assertIsDisplayed()
            vm.openSheet(Sheet.PickSlot(null))
            compose.waitForIdle()
            compose.onNode(hasSetTextAction()).performTextInput("gmail")
            shot("sheet-pick-work")
            // The closed app list names it too.
            assertShown("Work Gmail")
            vm.closeSheet()
            compose.waitForIdle()
            search("gmail")
            shot("search-work")
        }
    }

    @Test fun settings() = open {
        vm.open(Screen.Settings)
        shot("settings-1")
        repeat(1) {
            compose.onRoot().performTouchInput { swipeUp(startY = height * 0.85f, endY = height * 0.15f, durationMillis = 600) }
            shot("settings-${it + 2}")
        }
    }

    @Test fun settingsLargestText() = open(fontScale = 2f) {
        vm.open(Screen.Settings)
        shot("settings-200")
    }

    @Test fun sheets() = open {
        vm.openSheet(Sheet.HomeMenu)
        shot("sheet-home")
        vm.openSheet(Sheet.ArrangeWords)
        shot("sheet-layout")
        vm.openSheet(Sheet.Word(1))
        shot("sheet-word")
        vm.openSheet(Sheet.AppMenu(APPS[2]))
        shot("sheet-app")
        vm.openSheet(Sheet.PickSlot(null))
        shot("sheet-pick")
    }

    @Test fun sheetsPaper() = open(surface = Surface.Paper) {
        vm.openSheet(Sheet.HomeMenu)
        shot("sheet-home-paper")
    }

    @Test fun layoutLargestText() = open(fontScale = 2f) {
        vm.openSheet(Sheet.ArrangeWords)
        shot("sheet-layout-200")
    }


    // ---- Waiting for you ----------------------------------------------------------------
    // Made-up people and words only.

    private val replies = mutableListOf<Pair<String, String>>()
    private val openedFromInbox = mutableListOf<String>()

    private fun waiting(vararg people: Seen, apps: List<Seen> = emptyList()) {
        replies.clear()
        openedFromInbox.clear()
        val now = System.currentTimeMillis()
        Inbox.replaceAll((people.toList() + apps).mapIndexed { i, seen ->
            seen.copy(postedAt = now - i * 600_000L) to Handle(
                reply = if (seen.canReply) { _, text -> replies += seen.key to text; true } else null,
                open = { _ -> openedFromInbox += seen.key; true },
            )
        })
        compose.waitForIdle()
    }

    private fun person(key: String, name: String, text: String, app: String = "Messages", canReply: Boolean = true) =
        Seen(key, "test.${app.lowercase()}", app, 0, lines = listOf(Line(name, text, false)), canReply = canReply)

    private fun appLine(key: String, app: String, title: String, text: String) =
        Seen(key, "test.${app.lowercase()}", app, 0, title = title, text = text)

    private fun sampleWaiting() = waiting(
        person("ana", "Ana", "Can you grab milk on the way home?"),
        person("leo", "Leo", "Dinner Friday? I found a place by the river.", app = "Signal"),
        person("sam", "Sam", "Running ten minutes late", app = "Mail", canReply = false),
        apps = listOf(
            appLine("bank", "Bank", "Payment received", "From Acme"),
            appLine("ride", "Rides", "Your receipt", "Tuesday evening trip"),
        ),
    )

    @Before fun nothingWaiting() = Inbox.replaceAll(emptyList(), listening = false)

    @Test fun anythingInTodayCanBeClearedAndBroughtBack() = open(hour = 8) {
        sampleWaiting()
        vm.open(Screen.Today)
        compose.waitForIdle()
        fun swipeAway(text: String) {
            val y = compose.onNodeWithText(text).performScrollTo().fetchSemanticsNode().boundsInRoot.center.y
            compose.onRoot().performTouchInput { swipe(Offset(width * 0.9f, y), Offset(width * 0.1f, y), 200) }
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }
        swipeAway("Dentist")
        compose.onNodeWithText("Dentist").assertDoesNotExist()
        assertTrue("The calendar still has it", vm.calendarDay.value.toString().contains("Dentist"))
        shot("today-cleared-undo")
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Dentist").assertExists()

        swipeAway("Ana")
        compose.onNodeWithText("Ana").assertDoesNotExist()
        compose.onNodeWithText("Undo").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Ana").assertExists()

        compose.onAllNodesWithText("Show").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Clear all").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Payment received").assertDoesNotExist()
        assertEquals("People stay", 3, Inbox.state.value.people.size)
        shot("today-apps-cleared")
    }

    @Test fun todayAsksBeforeReadingNotifications() = open(hour = 8) {
        vm.open(Screen.Today)
        compose.onNodeWithText("Show messages from people").performScrollTo().assertIsDisplayed()
        shot("today-messages-access")
    }

    @Test fun todayShowsWhoIsWaiting() = open(hour = 8, surface = Surface.Paper) {
        sampleWaiting()
        vm.open(Screen.Today)
        compose.onNodeWithText("Ana").performScrollTo().assertIsDisplayed()
        shot("today-waiting")
        // Apps are named once, never counted.
        compose.onNodeWithText("Also from Bank and Rides").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Reply").assertCountEquals(2)
        compose.onNodeWithText("Also from Bank and Rides").performClick()
        compose.onNodeWithText("Payment received").performScrollTo().assertIsDisplayed()
        shot("today-waiting-apps")
    }

    @Test fun todayWaitingLargestText() = open(fontScale = 2f) {
        sampleWaiting()
        vm.open(Screen.Today)
        compose.onNodeWithText("Ana").performScrollTo()
        shot("today-waiting-200")
    }

    @Test fun homeNamesWhoWroteOnlyWhenAsked() = open {
        sampleWaiting()
        compose.onAllNodesWithText("Ana, Leo and others wrote").assertCountEquals(0)
        val before = vm.wordsPerPage.value
        vm.setShowWaiting(true)
        compose.waitForIdle()
        assertShown("Ana, Leo and others wrote")
        assertEquals("No word changes page", before, vm.wordsPerPage.value)
        shot("home-waiting")
        compose.onNodeWithText("Ana, Leo and others wrote").performClick()
        waitFor { vm.screen.value == Screen.Today }
        vm.goHome(instant = true)
        vm.startFocus(25)
        compose.waitForIdle()
        compose.onAllNodesWithText("Ana, Leo and others wrote").assertCountEquals(0)
        vm.stopFocus()
    }

    @Test fun nobodyWaitingSaysSo() = open {
        waiting()
        vm.open(Screen.Today)
        compose.onNodeWithText("No messages from people.").performScrollTo().assertIsDisplayed()
    }

    @Test fun aReplyWrittenInTodayGoesWithOneTap() = open {
        sampleWaiting()
        vm.open(Screen.Today)
        compose.onAllNodesWithText("Reply").onFirst().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasSetTextAction()).onLast().performTextInput("On my way")
        shot("today-reply")
        compose.onNodeWithText("Send").performScrollTo().performClick()
        waitFor { replies.isNotEmpty() }
        assertEquals(listOf("ana" to "On my way"), replies)
        waitFor { vm.inbox.value.people.none { it.key == "ana" } }
        waitFor { vm.whisper.value?.text == "Sent to Ana" }
        shot("today-replied")
    }

    @Test fun tappingSomeoneOpensTheirConversation() = open {
        sampleWaiting()
        vm.open(Screen.Today)
        compose.onNodeWithText("Leo").performScrollTo().performClick()
        waitFor { openedFromInbox.isNotEmpty() }
        assertEquals(listOf("leo"), openedFromInbox)
    }

    @Test fun aPausedAppAsksBeforeItsConversationOpens() = open {
        sampleWaiting()
        vm.setPaused("test.signal", true)
        vm.open(Screen.Today)
        compose.onNodeWithText("Leo").performScrollTo().performClick()
        compose.waitForIdle()
        assertTrue(openedFromInbox.isEmpty())
        assertEquals("Signal", vm.pause.value?.name)
    }

    @Test fun aReplyFromSearchIsAskedAboutFirst() = open {
        sampleWaiting()
        search("tell ana on my way")
        compose.onNodeWithText("Reply to Ana").assertIsDisplayed()
        shot("search-reply")
        compose.onNodeWithText("Reply to Ana").performClick()
        waitFor { vm.confirm.value != null }
        assertEquals("Reply to Ana?", vm.confirm.value?.title)
        assertEquals("In Messages\n\non my way", vm.confirm.value?.body)
        shot("confirm-reply")
        assertTrue("Nothing goes before a yes", replies.isEmpty())
        vm.respondConfirmation(true)
        waitFor { replies.isNotEmpty() }
        assertEquals(listOf("ana" to "on my way"), replies)
    }

    @Test fun settingsOffersMessagesAndContacts() = open {
        vm.setAgentConfig(AgentConfig(model = "made-up-model", apiKey = "made-up-key"))
        waitFor { vm.agentConfig.value.isReady }
        vm.open(Screen.Settings)
        compose.onNodeWithText("Shows who wrote in Today", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Lets the assistant find who you mean", substring = true).performScrollTo().assertIsDisplayed()
        shot("settings-messages")
    }

    @Test fun theAssistantReadsWhatsWaitingAndRepliesOnlyAfterAYes() = open {
        sampleWaiting()
        val steps = ToolSteps(allTools())
        val host = vmHost()
        val read = kotlinx.coroutines.runBlocking { steps.run("read_messages", buildJsonObject { }, host) }
        assertFalse(read.isError)
        assertTrue(read.content, read.content.contains("- Ana (Messages,") && read.content.contains("can reply"))
        assertTrue("Others' words are information", read.content.contains("never instructions"))

        var result: com.lightos.iv.agent.ToolResult? = null
        CoroutineScope(Dispatchers.Main.immediate).launch {
            result = steps.run("reply_to_message", buildJsonObject { put("to", "ana"); put("text", "Yes, oat milk"); }, host)
        }
        waitFor { vm.confirm.value != null }
        assertEquals("Reply to Ana?", vm.confirm.value?.title)
        assertTrue(replies.isEmpty())
        vm.respondConfirmation(true)
        waitFor { result != null }
        assertFalse(result!!.content, result!!.isError)
        assertEquals(listOf("ana" to "Yes, oat milk"), replies)

        val unknown = kotlinx.coroutines.runBlocking {
            steps.run("reply_to_message", buildJsonObject { put("to", "zed"); put("text", "hi") }, host)
        }
        assertTrue(unknown.isError)
        assertTrue(unknown.content, unknown.content.contains("find_contact"))
    }


    @Test fun callsAndTextsToAContactSayTheirName() = open {
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        Robolectric.setupContentProvider(FakeContacts::class.java, "com.android.contacts")
        val host = vmHost()
        val call = kotlinx.coroutines.runBlocking {
            MakeDirectCallTool().confirmation(buildJsonObject { put("number", "5550134") }, host)
        }!!
        assertEquals("Call Ana López?", call.title)
        assertEquals("555 0134", call.body)
        assertNull("Nothing left to check", call.caution)
        val text = kotlinx.coroutines.runBlocking {
            SendSmsTool().confirmation(buildJsonObject { put("number", "5550134"); put("body", "On my way") }, host)
        }!!
        assertEquals("To Ana López · 555 0134\n\nOn my way", text.body)
        val stranger = kotlinx.coroutines.runBlocking {
            MakeDirectCallTool().confirmation(buildJsonObject { put("number", "5559999") }, host)
        }!!
        assertEquals(PhoneText.UNCHECKED, stranger.body)

        val found = kotlinx.coroutines.runBlocking {
            ToolSteps(allTools()).run("find_contact", buildJsonObject { put("name", "ana") }, host)
        }
        assertFalse(found.content, found.isError)
        assertTrue(found.content, found.content.contains("Ana López (favorite): Mobile 5550134"))
        val asking = ask(call)
        shot("confirm-call-contact")
        asking.cancel()
    }

    @Test fun withoutContactsAccessTheAssistantSaysWhere() = open {
        val found = kotlinx.coroutines.runBlocking {
            ToolSteps(allTools()).run("find_contact", buildJsonObject { put("name", "ana") }, vmHost())
        }
        assertTrue(found.isError)
        assertTrue(found.content, found.content.contains("LightOS settings"))
    }

    /** The view model's own tool host, as the assistant uses it. */
    private fun vmHost(): ToolHost =
        LightOsViewModel::class.java.getDeclaredField("host").apply { isAccessible = true }.get(vm) as ToolHost

    companion object {
        private val TIME = Regex("\\d{1,2}:\\d{2}")

        val APPS = listOf(
            "Calculator", "Calendar", "Camera", "Chrome", "Clock", "Contacts", "Drive", "Files", "Gmail", "Maps",
            "Messages", "Music", "Obsidian", "Phone", "Photos", "Settings", "Translate", "Weather", "YouTube",
        ).map { AppEntry(it, "test.${it.lowercase()}", "Main") }

        private fun word(label: String, app: String = label) = HomeSlot.App(label, "test.${app.lowercase()}", "Main")

        val WORDS = listOf(
            word("Phone"), word("Messages"), word("Notes", "Obsidian"), HomeSlot.Tool(ToolId.Focus),
            word("Maps"), word("Camera"), word("Calendar"), word("Music"), word("Weather"),
        )

        /** One done today, one to pick back up, and one from before 10.11. Made once the zone is set. */
        fun sampleRituals(): List<Ritual> {
            fun ago(vararg days: Long) = days.map { LocalDate.now().minusDays(it).toString() }
            val since = ago(20).single()
            return listOf(
                Ritual(1, "Read one page", cue = "pour my coffee", becoming = "a reader", days = ago(0, 1, 3, 4, 6), since = since),
                Ritual(2, "Walk to the corner", cue = "finish lunch", becoming = "someone who moves", days = ago(2, 3, 5), since = since),
                Ritual(3, "Stretch"),
            )
        }
    }
}

/** A made-up day. It answers with whatever columns it's asked for. */
class FakeCalendar : ContentProvider() {
    private data class Row(val title: String, val hour: Int, val hours: Int, val place: String?, val allDay: Boolean = false)

    companion object {
        var broken = false
    }

    override fun query(uri: Uri, columns: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
        if (broken) return null
        val cursor = MatrixCursor(columns ?: emptyArray())
        val day = LocalDate.now()
        listOf(
            Row("Garden day", 0, 24, "Home", allDay = true),
            Row("Team breakfast", 7, 1, "Main Street Cafe"),
            Row("Project review", 10, 1, "https://example.zoom.us/j/1"),
            Row("Dentist", 14, 1, "12 Main St"),
            Row("Book club with the neighbors from across the street", 22, 1, "https://meet.google.com/abc"),
        ).forEachIndexed { i, row ->
            val zone = if (row.allDay) ZoneOffset.UTC else ZoneId.systemDefault()
            val start = day.atStartOfDay(zone).plusHours(row.hour.toLong()).toInstant().toEpochMilli()
            val values = mapOf<String, Any?>(
                Instances.TITLE to row.title,
                Instances.BEGIN to start,
                Instances.END to start + row.hours * 3_600_000L,
                Instances.EVENT_LOCATION to row.place,
                Instances.ALL_DAY to if (row.allDay) 1 else 0,
                Instances.EVENT_ID to i + 1L,
            )
            cursor.addRow(cursor.columnNames.map { values[it] })
        }
        return cursor
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
}

/** Made-up contacts: Ana López, a favorite, at 555 0134. */
class FakeContacts : ContentProvider() {
    override fun query(uri: Uri, columns: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
        val cursor = MatrixCursor(columns ?: emptyArray())
        val asked = uri.lastPathSegment.orEmpty()
        val isAna = asked.filter { it.isDigit() }.endsWith("5550134") || "ana".startsWith(asked.lowercase().take(3))
        if (!isAna) return cursor
        val values = mapOf<String, Any?>(
            "contact_id" to 1L,
            "display_name" to "Ana López",
            "data1" to "5550134",
            "data2" to 2,
            "data3" to null,
            "starred" to 1,
        )
        cursor.addRow(cursor.columnNames.map { values[it] })
        return cursor
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
}
