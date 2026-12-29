package io.github.gaboter.simplezapret

import android.app.Application
import io.github.gaboter.simplezapret.core.Resolver
import io.github.gaboter.simplezapret.data.Journal
import io.github.gaboter.simplezapret.data.Reports
import io.github.gaboter.simplezapret.data.SettingsStore
import io.github.gaboter.simplezapret.data.Traffic
import io.github.gaboter.simplezapret.data.Updates
import io.github.gaboter.simplezapret.engine.Searches
import io.github.gaboter.simplezapret.engine.Checks
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { SettingsStore(File(filesDir, "settings.json")) }
    val resolver by lazy { Resolver() }
    val updates by lazy { Updates(this, BuildConfig.VERSION_NAME) }
    val traffic by lazy { Traffic(File(filesDir, "traffic.txt")) }
    val reports by lazy { Reports(this) { settings.value } }

    override fun onCreate() {
        super.onCreate()
        Journal.open(File(filesDir, "journal.txt"))
        reports.install()
    }

    /** Живёт вместе с приложением: подбор не прерывается, если повернуть экран. */
    val checks by lazy { Checks(this) }
    val searches by lazy { Searches(this) }
}
