package io.github.gaboter.simplezapret

import android.app.Application
import io.github.gaboter.simplezapret.core.Resolver
import io.github.gaboter.simplezapret.data.SettingsStore
import io.github.gaboter.simplezapret.engine.Checks
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { SettingsStore(File(filesDir, "settings.json")) }
    val resolver by lazy { Resolver() }
    /** Живёт вместе с приложением: автотест не прерывается, если повернуть экран. */
    val checks by lazy { Checks(this) }
}
