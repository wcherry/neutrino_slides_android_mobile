package com.neutrino.slides

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.neutrino.slides.core.model.SlideItem
import com.neutrino.slides.core.model.SlidesSection

/** The bottom bar. Favorites, Shared and Trash are sections of Presentations. */
enum class Tab(val label: String) { SLIDES("Presentations"), RECENT("Recent"), OFFLINE("Offline"), SETTINGS("Settings") }

sealed class Route {
    data class Folder(val section: SlidesSection, val folderId: String, val title: String) : Route()
    data class Editor(val item: SlideItem) : Route()
    object Devices : Route()
    object AppLockSettings : Route()
    object Pairing : Route()
    object RecoveryKit : Route()
    object KeyCode : Route()
    object SetUpEncryption : Route()
    object Trash : Route()
}

/** Where the app is showing, for what arrives from outside the tabs — a link naming a presentation. */
class AppRouter {
    var tab by mutableStateOf(Tab.SLIDES)
    private val stacks = Tab.entries.associateWith { mutableStateListOf<Route>() }

    fun stack(tab: Tab): List<Route> = stacks.getValue(tab)
    val current: Route? get() = stacks.getValue(tab).lastOrNull()

    fun push(route: Route, on: Tab = tab) {
        tab = on
        stacks.getValue(on).add(route)
    }

    fun pop(): Boolean {
        val stack = stacks.getValue(tab)
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun popWhile(predicate: (Route) -> Boolean) {
        val stack = stacks.getValue(tab)
        while (stack.isNotEmpty() && predicate(stack.last())) stack.removeAt(stack.lastIndex)
    }

    fun select(tab: Tab) {
        if (this.tab == tab) stacks.getValue(tab).clear()
        this.tab = tab
    }

    fun open(item: SlideItem) {
        stacks.getValue(Tab.SLIDES).clear()
        push(Route.Editor(item), Tab.SLIDES)
    }

    var pendingLink by mutableStateOf<String?>(null)
    var linkError by mutableStateOf<String?>(null)
    var newDeckRequested by mutableStateOf(false)

    fun reset() {
        stacks.values.forEach { it.clear() }
        tab = Tab.SLIDES
        pendingLink = null
        linkError = null
        newDeckRequested = false
    }
}
