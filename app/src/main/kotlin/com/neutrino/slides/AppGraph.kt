package com.neutrino.slides

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.neutrino.slides.core.api.SlidesApi
import com.neutrino.slides.core.deck.SlideTheme
import com.neutrino.slides.core.service.DeviceSessionService
import com.neutrino.slides.core.service.OfflineCopies
import com.neutrino.slides.core.service.SlideContentService
import com.neutrino.slides.core.service.SlidesDriveService
import com.neutrino.slides.ui.editor.SlidePainter
import com.neutrino.shared.android.NeutrinoAccount
import com.neutrino.shared.android.net.NetworkMonitor
import com.neutrino.shared.core.api.NeutrinoApps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** Every long-lived object, built once per process. Main-thread confined. */
class AppGraph(context: Context) {
    val context: Context = context.applicationContext

    val account = NeutrinoAccount(this.context, NeutrinoApps.slides, "NeutrinoSlides-Android/${BuildConfig.VERSION_NAME}") { http, auth -> SlidesApi(http, auth) }
    val api: SlidesApi get() = account.api
    val prefs = SlidesPrefs(account.settings.prefs)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val network = NetworkMonitor(this.context)
    val isOnline: StateFlow<Boolean> = network.isOnline

    val offline = OfflineCopies(File(this.context.noBackupFilesDir, "offline-slides"))
    val content = SlideContentService(account.api, { account.keys.keyring() }, account.keyCheck, offline)
    val drive = SlidesDriveService(account.api, content, offline, scope) { isOnline.value }
    val sessions = DeviceSessionService(account.api, scope) { account.auth.config.headerSafeDeviceName(account.settings.deviceName) }
    val router = AppRouter()

    /** The account's own slide themes, once asked for: see [loadThemes]. */
    var themes by mutableStateOf<List<SlideTheme>?>(null)
        private set

    /** The built-in themes, with the server's after them. One of the server's replaces a built-in of the same name. */
    val allThemes: List<SlideTheme> get() = themes.orEmpty().let { stored -> SlideTheme.BUILT_IN.filter { b -> stored.none { it.name == b.name } } + stored }

    suspend fun loadThemes() { if (themes == null) runCatching { api.themes() }.onSuccess { themes = it } }

    init {
        account.onSignOut {
            drive.reset()
            themes = null
            SlidePainter.forget()
            offline.removeAll()
            File(this.context.cacheDir, "exports").deleteRecursively()
            router.reset()
        }
        network.start()
    }
}
