package io.github.gaboter.simplezapret.engine

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.core.content.ContextCompat
import io.github.gaboter.simplezapret.data.Network
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first

sealed interface BypassState {
    data object Off : BypassState
    data object Busy : BypassState
    /** since — время старта по часам, которые не зависят от перевода времени */
    data class On(val since: Long) : BypassState
    data class Failed(val reason: String) : BypassState
}

/** Ждёт, чем закончится включение. before — состояние до него: старая ошибка ответом не считается. */
suspend fun Flow<BypassState>.settled(before: BypassState): BypassState =
    dropWhile { it == before }.first { it is BypassState.On || it is BypassState.Failed }

/** Включение и выключение обхода из любого места приложения. */
object Bypass {
    internal val mutable = MutableStateFlow<BypassState>(BypassState.Off)
    val state: StateFlow<BypassState> = mutable

    fun start(context: Context) = send(context, BypassService.START)
    fun stop(context: Context) {
        if (state.value != BypassState.Off) context.startService(intent(context, BypassService.STOP))
    }

    /** Применить новые настройки, если обход работает. */
    fun reload(context: Context) {
        if (state.value is BypassState.On) context.startService(intent(context, BypassService.RELOAD))
    }

    private fun send(context: Context, action: String) = ContextCompat.startForegroundService(context, intent(context, action))
    private fun intent(context: Context, action: String) = Intent(context, BypassService::class.java).setAction(action)

    fun online(context: Context): Boolean = context.getSystemService(ConnectivityManager::class.java).activeNetwork != null

    /** Сеть под туннелем. Само приложение в туннель не входит, поэтому видит её напрямую. */
    fun network(context: Context): Network {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        return if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) Network.MOBILE else Network.WIFI
    }
}
