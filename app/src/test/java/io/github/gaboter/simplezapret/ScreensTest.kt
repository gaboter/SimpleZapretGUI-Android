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
    private val own = Builder.recipe("-d1 -d3+s")
    private val built = state.copy(settings = state.settings.withBuilt(Network.WIFI,
        listOf(BuildItem("my", "Мои сайты", Score(3, 6), Score(6, 6), own)), true, System.currentTimeMillis()))
    private fun working(stage: Stage) = state.copy(build = BuildRun.Working(BuildProgress(stage, if (stage == Stage.BLOCKED) Recipes.NONE else own,
        Stage.entries.filter { it <= stage }.associateWith { listOf("Discord", "Перестановка", "Вариант 12 из 40", "Круг 3 из 4", "Круг 1 из 4")[it.ordinal] },
        if (stage < Stage.POSITION) emptyMap() else mapOf("discord" to Found(own, Score(10, 10)), "my" to Found(Recipes.ALL[0], Score(4, 6)))), Network.WIFI))
    private fun done(dead: List<String>, vararg items: BuildItem) = state.copy(build = BuildRun.Done(BuildResult(items.toList(), dead, 62), Network.WIFI))
    private val youtube = BuildItem("youtube", "YouTube", open = true)
    private val discord = BuildItem("discord", "Discord", Score(44, 48), Score(48, 48), own)
    private val my = BuildItem("my", "Мои сайты", Score(12, 24), Score(20, 24), own)

    @Test fun homeOn() = shot("phone-home-on")
    @Test fun homeOff() = shot("phone-home-off", first)
    @Test fun homeBusy() = shot("phone-home-busy", UiState(BypassState.Busy))
    @Test fun homeCrash() = shot("phone-home-crash", state.copy(crashed = true))
    @Test fun homeBuild() = shot("phone-home-build", working(Stage.POSITION))
    @Test @Config(qualifiers = SMALL) fun homeFailedSmall() =
        shot("small-home-failed", UiState(BypassState.Failed("ByeDPI не запускается. Попробуйте другую стратегию"), health = mapOf("discord" to false, "youtube" to false)))
    @Test @Config(qualifiers = SMALL) fun crashSmall() = shot("small-crash", state.copy(crashed = true))

    @Test fun strategies() = shot("phone-strategies", start = Route.STRATEGIES)
    @Test fun strategiesFirst() = shot("phone-strategies-first", first, Route.STRATEGIES)
    @Test fun strategiesFixed() = shot("phone-strategies-fixed", state.copy(settings = state.settings.copy(strategy = "f-t6")), Route.STRATEGIES)
    @Test fun strategiesMine() = shot("phone-strategies-mine", built, Route.STRATEGIES)
    @Test fun strategy() = shot("phone-strategy", start = Route.STRATEGY, arg = "d1-mid")
    @Test fun strategyMine() = shot("phone-strategy-mine", built, Route.STRATEGY, own.id)
    @Test @Config(qualifiers = SMALL) fun strategyLongSmall() = shot("small-strategy", start = Route.STRATEGY, arg = "b-long")
    @Test fun custom() = shot("phone-custom", state.copy(settings = state.settings.copy(customArgs = "-d1 -s3+s -r1+s"), trial = Trial("custom", false, mapOf("youtube" to Score(20, 24)))), Route.CUSTOM)
    @Test fun customWrong() = shot("phone-custom-wrong", state.copy(settings = state.settings.copy(customArgs = "-d1 -p 1080")), Route.CUSTOM)

    @Test fun test() = shot("phone-test", start = Route.TEST)
    @Test fun testRunning() = shot("phone-test-running", state.copy(test = TestRun(true, Progress(14, 36, "x", false, "o-sni"), scores)), Route.TEST)
    @Test fun testFinal() = shot("phone-test-final", state.copy(test = TestRun(true, Progress(14, 36, "x", true, "d1", 2), scores)), Route.TEST)
    private val all = setOf("youtube", "discord", "my")
    @Test fun testDone() = shot("phone-test-done", state.copy(test = TestRun(scores = scores, finished = true, services = all)), Route.TEST)
    @Test fun testStopped() = shot("phone-test-stopped", state.copy(test = TestRun(scores = scores, stopped = true, services = all)), Route.TEST)
    @Test fun testNothing() = shot("phone-test-nothing", state.copy(test = TestRun(scores = mapOf("d1" to mapOf("youtube" to Score(0, 12))), finished = true, services = all)), Route.TEST)
    @Test fun testOffline() = shot("phone-test-offline", state.copy(online = false), Route.TEST)

    @Test fun build() = shot("phone-build", start = Route.BUILD)
    @Test fun buildUntested() = shot("phone-build-untested", first, Route.BUILD)
    @Test fun buildBlocked() = shot("phone-build-1", working(Stage.BLOCKED), Route.BUILD)
    @Test fun buildPosition() = shot("phone-build-3", working(Stage.POSITION), Route.BUILD)
    @Test fun buildDone() = shot("phone-build-done", done(emptyList(), youtube, discord, my), Route.BUILD)
    @Test fun buildPart() = shot("phone-build-part", done(listOf("flibusta.is"), discord, my.copy(after = Score(12, 24))), Route.BUILD)
    @Test fun buildSame() = shot("phone-build-same", done(emptyList(), discord.copy(after = Score(44, 48)), my.copy(after = Score(8, 24))), Route.BUILD)
    @Test fun buildNothing() = shot("phone-build-nothing", done(emptyList(), BuildItem("my", "Мои сайты", Score(0, 24))), Route.BUILD)
    @Test fun buildPaused() = shot("phone-build-paused", state.copy(network = Network.MOBILE, build = BuildRun.Paused(Stage.POSITION, Network.WIFI)), Route.BUILD)
    @Test fun buildInterrupted() = shot("phone-build-interrupted", state.copy(build = BuildRun.Interrupted(Stage.POSITION, Network.WIFI)), Route.BUILD)
    @Test @Config(qualifiers = SMALL) fun buildSmall() = shot("small-build-3", working(Stage.POSITION), Route.BUILD)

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

    @Test @Config(qualifiers = TABLET) fun tabletStrategies() = shot("tablet-strategies")
    @Test @Config(qualifiers = TABLET) fun tabletFirst() = shot("tablet-strategies-first", first)
    @Test @Config(qualifiers = TABLET) fun tabletTest() = shot("tablet-test", state.copy(test = TestRun(true, Progress(14, 36, "x", false, "o-sni"), scores)), Route.TEST)
    @Test @Config(qualifiers = TABLET) fun tabletBuild() = shot("tablet-build", working(Stage.POSITION), Route.BUILD)
    @Test @Config(qualifiers = TABLET) fun tabletBuildDone() = shot("tablet-build-done", done(emptyList(), youtube, discord, my), Route.BUILD)
    @Test @Config(qualifiers = TABLET) fun tabletDetector() = shot("tablet-detector", start = Route.DETECTOR)
    @Test @Config(qualifiers = TABLET) fun tabletSettings() = shot("tablet-settings", start = Route.SETTINGS)
    @Test @Config(qualifiers = TABLET) fun tabletSites() = shot("tablet-sites", start = Route.SITES)
    @Test @Config(qualifiers = TABLET) fun tabletNothing() = shot("tablet-build-nothing", done(emptyList(), BuildItem("my", "Мои сайты", Score(0, 24))), Route.BUILD)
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

    @Test fun buildStartsOnlyForWhatIsBroken() {
        var started: Set<String>? = null
        open(start = Route.STRATEGIES, a = object : Actions() { override fun startBuild(services: Set<String>) { started = services } })
        tap("Автоподбор")
        rule.onNodeWithText("Начать подбор").performClick()
        assertEquals(setOf("discord", "my"), started)      // YouTube уже открывается на 100%
    }

    @Test fun stoppingBuildAsksFirst() {
        var kept: Boolean? = null
        open(working(Stage.POSITION), Route.BUILD, object : Actions() { override fun stopBuild(keep: Boolean) { kept = keep } })
        rule.onNodeWithText("Остановить").performClick()
        assertEquals(null, kept)
        save("phone-build-stop")
        rule.onNodeWithText("Продолжить подбор").performClick()
        rule.onNodeWithText("Остановить подбор?").assertDoesNotExist()
        rule.onNodeWithText("Остановить").performClick()
        rule.onNodeWithText("Сохранить и остановить").performClick()
        assertEquals(true, kept)
    }

    @Test fun ownStrategyIsRenamedAndDeleted() {
        var now by mutableStateOf(built.settings)
        rule.setContent { AppScreen(built.copy(settings = now), object : Actions() {
            override fun settings(change: (Settings) -> Settings) { now = change(now) }
        }, Route.STRATEGY, own.id) }
        rule.onNodeWithContentDescription("Переименовать").performClick()
        rule.onNodeWithContentDescription("Название").performTextReplacement("Домашняя")
        rule.onNodeWithText("Сохранить").performClick()
        assertEquals("Домашняя", now.mine.single().title)
        rule.onNodeWithContentDescription("Удалить стратегию").performClick()
        rule.onNodeWithText("Удалить").performClick()
        rule.waitForIdle()
        assertTrue(now.mine.isEmpty())
        rule.onNodeWithText("Все стратегии").assertExists()
    }

    @Test fun notificationOpensBuild() {
        rule.setContent { AppScreen(working(Stage.STABLE), Actions(), jump = Route.BUILD) }
        rule.onNodeWithText("Проверка на стабильность").assertExists()
    }
}
