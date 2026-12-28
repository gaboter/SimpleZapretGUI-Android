package io.github.gaboter.simplezapret

import android.graphics.Bitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import io.github.gaboter.simplezapret.core.*
import io.github.gaboter.simplezapret.data.Network
import io.github.gaboter.simplezapret.data.Release
import io.github.gaboter.simplezapret.data.Settings
import io.github.gaboter.simplezapret.data.Update
import io.github.gaboter.simplezapret.engine.BypassState
import io.github.gaboter.simplezapret.engine.TestRun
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

    private fun shot(name: String, s: UiState = state, start: Route = Route.HOME, a: Actions = Actions()) {
        rule.mainClock.autoAdvance = s.bypass != BypassState.Busy
        rule.setContent { AppScreen(s, a, start) }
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

    @Test fun homeOn() = shot("phone-home-on")
    @Test fun homeOff() = shot("phone-home-off", UiState(health = mapOf("discord" to false, "youtube" to null)))
    @Test fun homeBusy() = shot("phone-home-busy", UiState(BypassState.Busy))
    @Test @Config(qualifiers = SMALL) fun homeFailedSmall() =
        shot("small-home-failed", UiState(BypassState.Failed("ByeDPI не запускается. Попробуйте другую стратегию"), health = mapOf("discord" to false, "youtube" to false)))
    @Test fun test() = shot("phone-test", start = Route.TEST)
    @Test fun testRunning() = shot("phone-test-running",
        state.copy(test = TestRun(true, Progress(14, 26, "x", false), scores)), Route.TEST)
    @Test fun testFirst() = shot("phone-test-first", UiState(), Route.TEST)
    @Test fun detector() = shot("phone-detector", start = Route.DETECTOR)
    @Test fun settings() = shot("phone-settings", start = Route.SETTINGS)
    @Test @Config(qualifiers = SMALL) fun settingsSmall() = shot("small-settings", start = Route.SETTINGS)
    @Test fun sites() = shot("phone-sites", start = Route.SITES)
    @Test fun apps() = shot("phone-apps", start = Route.APPS)
    @Test fun shortcut() = shot("phone-shortcut", start = Route.SHORTCUT)

    @Test fun shortcutPinsChosenApp() {
        var chosen = ""
        rule.setContent { AppScreen(state, object : Actions() { override fun pinShortcut(app: AppInfo) { chosen = app.name } }, Route.SETTINGS) }
        rule.onNodeWithText("Ярлык с обходом").performClick()
        rule.onNodeWithText("Браузер").performClick()
        assertEquals("Браузер", chosen)
    }

    @Test fun strategy() = shot("phone-strategy", start = Route.STRATEGY)
    @Test fun custom() = shot("phone-custom", start = Route.CUSTOM)
    @Test @Config(qualifiers = TABLET) fun tabletTest() = shot("tablet-test")
    @Test @Config(qualifiers = TABLET) fun tabletDetector() = shot("tablet-detector", start = Route.DETECTOR)
    @Test @Config(qualifiers = TABLET) fun tabletSettings() = shot("tablet-settings", start = Route.SETTINGS)

    @Test fun about() = shot("phone-about", state.copy(update = Update.Found(Release("1.2.0", "Новые стратегии", "", 1))), Route.ABOUT)
    @Test fun aboutBlocked() = shot("phone-about-blocked", state.copy(update = Update.Failed("Play Защита заблокировала установку", true)), Route.ABOUT)
    @Test fun aboutLoading() = shot("phone-about-loading", state.copy(update = Update.Loading(.4f)), Route.ABOUT)
    @Test @Config(qualifiers = TABLET) fun tabletAbout() = shot("tablet-about", state.copy(update = Update.Latest), Route.ABOUT)
    @Test fun report() = shot("phone-report", state.copy(report = "SimpleZapret 1.1.0\n\nОшибки\nнет"), Route.REPORT)
    @Test @Config(qualifiers = SMALL) fun crashSmall() = shot("small-crash", state.copy(crashed = true))

    @Test fun aboutOpensFromHomeAndChecksUpdate() {
        var checks = 0
        rule.setContent { AppScreen(state, object : Actions() { override fun checkUpdate() { checks++ } }) }
        rule.onNodeWithContentDescription("О программе").performClick()
        rule.onNodeWithText("Проверяю обновления").assertIsDisplayed()
        assertEquals(1, checks)
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.onNodeWithText("Обход работает").assertIsDisplayed()
    }

    @Test fun switchTogglesAndTabsWork() {
        var toggled = 0
        rule.setContent { AppScreen(state, object : Actions() { override fun toggle() { toggled++ } }) }
        rule.onNode(hasStateDescription("Работает")).performClick()
        assertEquals(1, toggled)
        rule.onNodeWithText("Детектор").performClick()
        rule.onNodeWithText("Детектор блокировок").assertIsDisplayed()
        rule.onNodeWithText("Настройки").performClick()
        rule.onNodeWithText("Сайты для обхода").performClick()
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.onNodeWithText("Журнал").assertExists()
    }

    @Test fun siteIsAddedFromField() {
        var now = Settings()
        rule.setContent { AppScreen(UiState(settings = now), object : Actions() {
            override fun settings(change: (Settings) -> Settings) { now = change(now) }
        }, Route.SITES) }
        rule.onNodeWithContentDescription("Адрес сайта").performTextInput("https://Example.com/page")
        rule.onNodeWithText("Добавить").performClick()
        assertEquals(listOf("example.com"), now.mySites)
        rule.onNodeWithContentDescription("Адрес сайта").performTextInput("ерунда")
        rule.onNodeWithText("Добавить").performClick()
        rule.onNodeWithText("Нужен адрес сайта", substring = true).assertExists()
        assertTrue(now.mySites.size == 1)
    }
}
