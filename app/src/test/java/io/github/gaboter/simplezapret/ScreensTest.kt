package io.github.gaboter.simplezapret

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Release
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.data.Update
import io.github.gaboter.simplezapret.engine.*
import io.github.gaboter.simplezapret.ui.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PHONE = "w412dp-h917dp-xhdpi"
private const val SMALL = "w320dp-h568dp-xhdpi"
private const val TABLET = "w1280dp-h800dp-land-mdpi"

/** Рисует экраны в build/screens и проверяет, что по ним можно пройти. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = PHONE)
class ScreensTest {
    @get:Rule val rule = createComposeRule()

    private val scores = Recipes.ALL.take(6).mapIndexed { i, r ->
        r.id to mapOf("youtube" to Score(12 - i * 2, 12), "discord" to Score(12 - i, 12), "my" to Score(5 - i.coerceAtMost(5), 6))
    }.toMap() + ("none" to mapOf("youtube" to Score(1, 12), "discord" to Score(0, 12)))
    private val report = TestReport(System.currentTimeMillis(), scores,
        mapOf("youtube" to TestReport.Pick("d1", "d1-mid"), "discord" to TestReport.Pick("d1-mid"), "my" to TestReport.Pick("d1")))
    private val state = UiState(
        BypassState.On(0), 5048, Settings(mySites = listOf("example.com", "signal.org"), reports = mapOf(Network.WIFI to report)),
        health = mapOf("discord" to true, "youtube" to true), traffic = 12_480_000_000,
        detections = listOf(
            Detection("discord.com", Kind.SNI, withBypass = true),
            Detection("youtube.com", Kind.SLOW, listOf("Скорость 14 КБ/с при 2100 КБ/с у контрольного сайта."), true),
            Detection("example.net", Kind.IP), Detection("blocked.org", Kind.CUT), Detection("wait.org"),
        ),
        apps = listOf(AppInfo("a", "Банк"), AppInfo("b", "Браузер")), journal = listOf("28.12 12:00:00  Обход включён"),
    )

    private fun shot(name: String, s: UiState = state, start: Route = Route.HOME, arg: String = "", a: Actions = Actions()) {
        rule.mainClock.autoAdvance = s.bypass != BypassState.Busy
        rule.setContent { AppScreen(s, a, start, arg) }
        if (s.bypass == BypassState.Busy) rule.mainClock.advanceTimeBy(700)
        save(name)
    }

    private fun save(name: String) {
        val file = File("build/screens/$name.png").apply { parentFile!!.mkdirs() }
        // captureToImage в Robolectric ждёт перерисовку окна, которой не бывает
        val view = (rule.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        val bmp = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(android.graphics.Canvas(bmp))
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val first = UiState(health = mapOf("discord" to false, "youtube" to null))
    private val own = Search.recipe(listOf("-d1", "-d3+s"))
    private val measured = Recipes.ALL.mapIndexed { i, r -> Tried(r, 4, mapOf("youtube|a|1.3" to Score(44 - i, 48), "discord|b|1.3" to Score(maxOf(0, 40 - i * 2), 40), "my|c|1.3" to Score(8 - i / 6, 8))) } +
        Tried(own, 9, mapOf("youtube|a|1.3" to Score(107, 108), "discord|b|1.3" to Score(88, 90), "my|c|1.3" to Score(18, 18)))
    private val youtube = FoundItem("youtube", "YouTube", Score(44, 48), Score(48, 48), listOf(own, Recipes.ALL[0]), true)
    private val discord = FoundItem("discord", "Discord", Score(40, 40), Score(40, 40), listOf(Recipes.byId("d1-mid")!!))
    private val my = FoundItem("my", "Мои сайты", Score(2, 8), Score(8, 8), listOf(own), true)
    private fun result(dead: List<String>, vararg items: FoundItem) = SearchResult(items.toList(), dead, 318, measured)
    private val built = state.copy(settings = state.settings.withResult(Network.WIFI, result(emptyList(), youtube, discord, my), System.currentTimeMillis()))
    private fun working(stage: Stage, part: Float? = null) = built.copy(search = SearchRun.Working(SearchProgress(stage, 127, 194, part,
        mapOf("youtube" to Found(own, Score(43, 44)), "discord" to Found(Recipes.ALL[2], Score(40, 40))),
        if (stage == Stage.SEARCH) listOf("i.ytimg.com", "signal.org") else emptyList()), Network.WIFI))
    private fun done(dead: List<String>, vararg items: FoundItem) = built.copy(search = SearchRun.Done(result(dead, *items)))

    @Test fun homeOn() = shot("phone-home-on", built)
    @Test fun homeOff() = shot("phone-home-off", first)
    @Test fun homeBusy() = shot("phone-home-busy", UiState(BypassState.Busy))
    @Test fun homeCrash() = shot("phone-home-crash", state.copy(crashed = true))
    @Test fun homeBuild() = shot("phone-home-search", working(Stage.SEARCH))
    @Test @Config(qualifiers = SMALL) fun homeFailedSmall() =
        shot("small-home-failed", UiState(BypassState.Failed("ByeDPI не запускается. Попробуйте другую стратегию"), health = mapOf("discord" to false, "youtube" to false)))
    @Test @Config(qualifiers = SMALL) fun crashSmall() = shot("small-crash", state.copy(crashed = true))

    @Test fun strategies() = shot("phone-strategies", built, Route.STRATEGIES)
    @Test fun strategiesFirst() = shot("phone-strategies-first", first, Route.STRATEGIES)
    @Test fun strategiesFixed() = shot("phone-strategies-fixed", built.copy(settings = built.settings.copy(strategy = own.id, customArgs = "-d1 -s3+s")), Route.STRATEGIES)
    @Test @Config(qualifiers = SMALL) fun strategiesSmall() = shot("small-strategies", built, Route.STRATEGIES)
    @Test fun strategy() = shot("phone-strategy", built, Route.STRATEGY, "d1-mid")
    @Test fun strategyMine() = shot("phone-strategy-mine", built, Route.STRATEGY, own.id)
    @Test @Config(qualifiers = SMALL) fun strategyLongSmall() = shot("small-strategy", built, Route.STRATEGY, "b-long")
    @Test fun custom() = shot("phone-custom", state.copy(settings = state.settings.copy(customArgs = "-d1 -s3+s -r1+s"), trial = Trial("custom", false, mapOf("youtube" to Score(20, 24)))), Route.CUSTOM)
    @Test fun customWrong() = shot("phone-custom-wrong", state.copy(settings = state.settings.copy(customArgs = "-d1 -p 1080")), Route.CUSTOM)

    @Test fun search() = shot("phone-search", built, Route.SEARCH)
    @Test fun searchOffline() = shot("phone-search-offline", first.copy(online = false, settings = Settings(searchMinutes = 10)), Route.SEARCH)
    @Test fun searchReady() = shot("phone-search-1", working(Stage.READY, .4f), Route.SEARCH)
    @Test fun searchNew() = shot("phone-search-2", working(Stage.SEARCH), Route.SEARCH)
    @Test fun searchCompare() = shot("phone-search-3", working(Stage.COMPARE, .75f), Route.SEARCH)
    @Test fun searchDone() = shot("phone-search-done", done(listOf("flibusta.is"), youtube, discord, my), Route.SEARCH)
    @Test fun searchNothing() = shot("phone-search-nothing", done(emptyList(), FoundItem("my", "Мои сайты", Score(0, 24))), Route.SEARCH)
    @Test fun searchPaused() = shot("phone-search-paused", state.copy(network = Network.MOBILE, search = SearchRun.Paused(Network.WIFI)), Route.SEARCH)
    @Test fun searchInterrupted() = shot("phone-search-interrupted", state.copy(search = SearchRun.Interrupted(Network.WIFI)), Route.SEARCH)
    @Test fun searchFailed() = shot("phone-search-failed", state.copy(search = SearchRun.Failed("Нет интернета или не отвечает DNS")), Route.SEARCH)
    @Test @Config(qualifiers = SMALL) fun searchSmall() = shot("small-search", working(Stage.SEARCH), Route.SEARCH)

    @Test fun detector() = shot("phone-detector", start = Route.DETECTOR)
    @Test fun detectorFirst() = shot("phone-detector-first", first, Route.DETECTOR)
    @Test fun settings() = shot("phone-settings", start = Route.SETTINGS)
    @Test @Config(qualifiers = SMALL) fun settingsSmall() = shot("small-settings", start = Route.SETTINGS)
    @Test fun sites() = shot("phone-sites", start = Route.SITES)
    @Test fun apps() = shot("phone-apps", state.copy(settings = state.settings.copy(excludedApps = setOf("a"))), Route.APPS)
    @Test fun appsLoading() = shot("phone-apps-loading", state.copy(apps = null), Route.APPS)
    @Test fun shortcut() = shot("phone-shortcut", start = Route.SHORTCUT)
    @Test fun journal() = shot("phone-journal", start = Route.JOURNAL)
    @Test fun journalEmpty() = shot("phone-journal-empty", UiState(), Route.JOURNAL)
    @Test fun about() = shot("phone-about", state.copy(update = Update.Found(Release("1.2.0", "Новые стратегии", "", 1))), Route.ABOUT)
    @Test fun aboutBlocked() = shot("phone-about-blocked", state.copy(update = Update.Failed("Play Защита заблокировала установку", true)), Route.ABOUT)
    @Test fun aboutLoading() = shot("phone-about-loading", state.copy(update = Update.Loading(.4f)), Route.ABOUT)
    @Test fun report() = shot("phone-report", state.copy(report = "SimpleZapret 1.1.0\n\nОшибки\nнет"), Route.REPORT)

    @Test @Config(qualifiers = TABLET) fun tabletStrategies() = shot("tablet-strategies", built)
    @Test @Config(qualifiers = TABLET) fun tabletFirst() = shot("tablet-strategies-first", first)
    @Test @Config(qualifiers = TABLET) fun tabletSearch() = shot("tablet-search", working(Stage.SEARCH), Route.SEARCH)
    @Test @Config(qualifiers = TABLET) fun tabletDone() = shot("tablet-search-done", done(listOf("flibusta.is"), youtube, discord, my), Route.SEARCH)
    @Test @Config(qualifiers = TABLET) fun tabletDetector() = shot("tablet-detector", start = Route.DETECTOR)
    @Test @Config(qualifiers = TABLET) fun tabletSettings() = shot("tablet-settings", start = Route.SETTINGS)
    @Test @Config(qualifiers = TABLET) fun tabletSites() = shot("tablet-sites", start = Route.SITES)
    @Test @Config(qualifiers = TABLET) fun tabletAbout() = shot("tablet-about", state.copy(update = Update.Latest), Route.ABOUT)

    // ------------------------------------------------ поведение
    private fun open(s: UiState = state, start: Route = Route.HOME, a: Actions = Actions()) = rule.setContent { AppScreen(s, a, start) }
    private fun tap(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()

    @Test fun shortcutPinsChosenApp() {
        var chosen = ""
        open(start = Route.SETTINGS, a = object : Actions() { override fun pinShortcut(app: AppInfo) { chosen = app.name } })
        tap("Ярлык с обходом")
        rule.onNodeWithText("Браузер").performClick()
        assertEquals("Браузер", chosen)
    }

    @Test fun aboutOpensFromHomeAndChecksUpdate() {
        var checks = 0
        open(a = object : Actions() { override fun checkUpdate() { checks++ } })
        rule.onNodeWithContentDescription("О программе").performClick()
        rule.onNodeWithText("Проверяю обновления").assertIsDisplayed()
        assertEquals(1, checks)
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.onNodeWithText("Обход работает").assertIsDisplayed()
    }

    @Test fun switchTogglesAndTabsWork() {
        var toggled = 0
        open(a = object : Actions() { override fun toggle() { toggled++ } })
        rule.onNode(hasStateDescription("Работает")).performClick()
        assertEquals(1, toggled)
        rule.onNodeWithText("Детектор").performClick()
        rule.onNodeWithText("Проверить сразу").assertExists()
        rule.onNodeWithText("Настройки").performClick()
        tap("Сайты")
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.onNodeWithText("Журнал").assertExists()
    }

    @Test fun siteIsAddedFromField() {
        var now = Settings()
        open(UiState(settings = now), Route.SITES, object : Actions() {
            override fun settings(change: (Settings) -> Settings) { now = change(now) }
        })
        rule.onNodeWithContentDescription("Адреса через пробел").performTextInput("https://Example.com/page")
        rule.onNodeWithText("Добавить").performClick()
        assertEquals(listOf("example.com"), now.mySites)
        rule.onNodeWithContentDescription("Адреса через пробел").performTextInput("ерунда")
        rule.onNodeWithText("Добавить").performClick()
        rule.onNodeWithText("Не похоже на адрес", substring = true).assertExists()
        assertTrue(now.mySites.size == 1)
    }

    @Test fun strategyIsChosenInOneTap() {
        var now by mutableStateOf(built.settings)
        rule.setContent { AppScreen(built.copy(settings = now), object : Actions() {
            override fun settings(change: (Settings) -> Settings) { now = change(now) }
        }, Route.STRATEGIES) }
        assertEquals(Settings.AUTO, now.strategy)
        rule.onNode(isSelectable() and hasText(Recipes.ALL[1].title)).performScrollTo().performClick().assertIsSelected()
        assertEquals(Recipes.ALL[1].id, now.strategy)
        rule.onNode(isSelectable() and hasText("Лучшая для каждого сервиса")).performScrollTo().assertIsNotSelected().performClick()
        assertEquals(Settings.AUTO, now.strategy)
        // пустую свою строку включать нечем, открывается её экран
        rule.onNode(isSelectable() and hasText("Своя строка")).performClick()
        rule.onNodeWithText("Сохранить и включить").assertExists()
        assertEquals(Settings.AUTO, now.strategy)
    }

    @Test fun searchStartsWithChosenTime() {
        var now by mutableStateOf(built.settings); var started = 0
        rule.setContent { AppScreen(built.copy(settings = now), object : Actions() {
            override fun settings(change: (Settings) -> Settings) { now = change(now) }
            override fun startSearch() { started++ }
        }, Route.STRATEGIES) }
        rule.onNodeWithText("Найти лучшую").performClick()
        rule.onNodeWithText("Без ограничения").assertExists()
        rule.onNodeWithContentDescription("Сколько искать").performTouchInput { click(centerLeft) }
        assertEquals(3, now.searchMinutes)
        rule.onNodeWithContentDescription("Сколько искать").performTouchInput { swipeRight(left, right - 2) }
        assertEquals(0, now.searchMinutes)
        rule.onNodeWithText("Начать").performClick()
        assertEquals(1, started)
    }

    @Test fun stoppingSearchAsksFirst() {
        var finished = 0
        open(working(Stage.SEARCH), Route.SEARCH, object : Actions() { override fun finishSearch() { finished++ } })
        rule.onNodeWithText("Остановить").performClick()
        save("phone-search-stop")
        rule.onNodeWithText("Искать дальше").performClick()
        rule.onNodeWithText("Остановить подбор?").assertDoesNotExist()
        rule.onNodeWithText("Остановить").performClick()
        rule.onNodeWithText("Включить лучшую из найденных").performClick()
        assertEquals(1, finished)
    }

    @Test fun ownStrategyIsRenamedAndDeleted() {
        var now by mutableStateOf(built.settings)
        rule.setContent { AppScreen(built.copy(settings = now), object : Actions() {
            override fun settings(change: (Settings) -> Settings) { now = change(now) }
        }, Route.STRATEGY, own.id) }
        rule.onNodeWithContentDescription("Переименовать").performClick()
        rule.onNodeWithContentDescription("Название").performTextReplacement("Домашняя")
        rule.onNodeWithText("Сохранить").performClick()
        assertEquals("Домашняя", now.recipe(own.id)!!.title)
        rule.onNodeWithContentDescription("Удалить стратегию").performClick()
        rule.onNodeWithText("Удалить").performClick()
        rule.waitForIdle()
        assertEquals(null, now.recipe(own.id))
        rule.onNodeWithText("Одна на всё").assertExists()
    }

    @Test fun notificationOpensSearch() {
        rule.setContent { AppScreen(working(Stage.SEARCH), Actions(), jump = Route.SEARCH) }
        rule.onNodeWithText("Собираю новые").assertExists()
    }
}
