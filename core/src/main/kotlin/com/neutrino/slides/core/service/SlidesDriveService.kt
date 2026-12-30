package com.neutrino.slides.core.service

import com.neutrino.shared.core.api.ApiException
import com.neutrino.slides.core.api.SlidesApi
import com.neutrino.slides.core.model.DeviceSession
import com.neutrino.slides.core.model.SlideItem
import com.neutrino.slides.core.model.SlidesSection
import com.neutrino.shared.core.api.DriveDate
import com.neutrino.shared.core.api.FileDto
import com.neutrino.shared.core.api.FolderDto
import com.neutrino.slides.core.deck.PptxCodec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

class NotAvailable : Exception("That presentation is no longer available.")
class NeedsConnection : Exception("That needs a connection.")

/**
 * Browses and organises presentations through Drive's own APIs. Optimistic: the local model moves
 * first and is rolled back if the server refuses. Offline, changes are refused up front rather than
 * queued — the iOS app has no queue either, and silently dropping one would be worse. Main-thread confined.
 */
class SlidesDriveService(
    private val api: SlidesApi,
    private val content: SlideContentService,
    private val offline: OfflineCopies?,
    private val scope: CoroutineScope,
    private val isOnline: () -> Boolean,
) {
    val allItems = MutableStateFlow<List<SlideItem>>(emptyList())
    val recentItems = MutableStateFlow<List<SlideItem>>(emptyList())
    val starredItems = MutableStateFlow<List<SlideItem>>(emptyList())
    val sharedItems = MutableStateFlow<List<SlideItem>>(emptyList())
    val trashItems = MutableStateFlow<List<SlideItem>>(emptyList())
    private val _loading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _loading
    val error = MutableStateFlow<String?>(null)

    /** The last listing could not reach the server, though the device may think it is online. Shown inline, never as a dialog. */
    val unreachable = MutableStateFlow(false)

    fun items(section: SlidesSection, parentId: String? = null) = when (section) {
        SlidesSection.HOME -> allItems.value.filter { it.parentId == parentId }
        SlidesSection.RECENT -> recentItems.value
        SlidesSection.FAVORITES -> starredItems.value
        SlidesSection.SHARED -> sharedItems.value
        SlidesSection.TRASH -> trashItems.value
    }

    fun item(id: String) = (allItems.value + recentItems.value + starredItems.value + sharedItems.value + trashItems.value).firstOrNull { it.id == id }

    fun isDescendant(child: String?, folderId: String): Boolean {
        var current = child
        var guard = allItems.value.size + 1
        while (current != null && guard-- > 0) {
            if (current == folderId) return true
            current = allItems.value.firstOrNull { it.id == current }?.parentId
        }
        return false
    }

    /** For a link naming a presentation no listing has loaded. */
    suspend fun fetchItem(id: String): SlideItem {
        val info = api.fileInfo(id)?.takeIf { it.isLive && it.isPresentation } ?: throw NotAvailable()
        return info.asItem()
    }

    suspend fun load(section: SlidesSection, parentId: String? = null) {
        _loading.value = true
        error.value = null
        try {
            when (section) {
                SlidesSection.HOME -> {
                    val listing = api.folderContents(parentId)
                    val found = listing.folders.map(::folder) + slides(listing.files)
                    allItems.update { items -> items.filter { it.parentId != parentId } + found.map { if (parentId == null) it.copy(parentId = null) else it } }
                }
                SlidesSection.RECENT -> recentItems.value = slides(api.recent().files).take(RECENT_LIMIT)
                SlidesSection.FAVORITES -> api.starred().let { starredItems.value = it.folders.map(::folder) + slides(it.files) }
                SlidesSection.SHARED -> api.sharedWithMe().let { l ->
                    sharedItems.value = l.folders.map { folder(it).copy(parentId = null, isStarred = false, isShared = true) } + slides(l.files, shared = true)
                }
                SlidesSection.TRASH -> api.trash().let { l ->
                    trashItems.value = l.folders.map { SlideItem(it.id, it.name, SlideItem.ItemType.FOLDER, null, modifiedAt = DriveDate.parse(it.deletedAt) ?: Instant.EPOCH, isTrashed = true) } +
                        l.files.filter { SlideItem.isPresentation(it.mimeType) }.map {
                            SlideItem(it.id, it.name, SlideItem.ItemType.FILE, null, it.sizeBytes, DriveDate.parse(it.deletedAt) ?: Instant.EPOCH, isTrashed = true, mimeType = it.mimeType)
                        }
                }
            }
            unreachable.value = false
        } catch (e: ApiException.Network) {
            unreachable.value = true
        } catch (e: Exception) {
            if (isOnline()) error.value = e.message
        } finally {
            _loading.value = false
        }
    }

    private fun slides(files: List<FileDto>, shared: Boolean = false) = files.filter { SlideItem.isPresentation(it.mimeType) }.map { SlideContentService.item(it, shared) }

    private fun requireOnline() { if (!isOnline()) throw NeedsConnection() }

    fun createFolder(name: String, parentId: String?) {
        if (!isOnline()) { error.value = NeedsConnection().message; return }
        val placeholder = SlideItem(UUID.randomUUID().toString(), name, SlideItem.ItemType.FOLDER, parentId, modifiedAt = Instant.now())
        allItems.update { it + placeholder }
        scope.launch {
            try {
                val created = folder(api.createFolder(name, parentId)).copy(parentId = parentId)
                allItems.update { items -> items.map { if (it.id == placeholder.id) created else it } }
            } catch (e: Exception) {
                allItems.update { items -> items.filter { it.id != placeholder.id } }
                error.value = e.message
            }
        }
    }

    suspend fun createPresentation(name: String, parentId: String?): SlideItem {
        requireOnline()
        val item = content.create(name.trim().ifEmpty { "Untitled presentation" }, parentId).copy(parentId = parentId)
        allItems.update { it + item }
        return item
    }

    /** Drive has no copy: decrypted and saved as a new file under a fresh key, everything it carries included. */
    suspend fun duplicate(itemId: String): SlideItem {
        requireOnline()
        val source = item(itemId)?.takeIf { it.isPresentation } ?: throw NotAvailable()
        val loaded = content.load(source.id)
        val copy = content.create("${source.displayName} copy", if (source.isShared) null else source.parentId, loaded.file)
            .copy(parentId = if (source.isShared) null else source.parentId)
        allItems.update { it + copy }
        return copy
    }

    /** A presentation keeps its `.pptx` whatever was typed. */
    fun rename(itemId: String, newName: String) {
        val existing = item(itemId) ?: return
        if (!isOnline()) { error.value = NeedsConnection().message; return }
        val finalName = if (existing.isFolder) newName.trim() else PptxCodec.withExtension(newName.trim())
        val previous = existing.name
        applyEverywhere(itemId) { it.copy(name = finalName) }
        offline?.rename(itemId, finalName)
        scope.launch {
            try {
                if (existing.isFolder) api.updateFolder(itemId, name = finalName) else api.updateFile(itemId, name = finalName)
            } catch (e: Exception) {
                applyEverywhere(itemId) { it.copy(name = previous) }
                offline?.rename(itemId, previous)
                error.value = e.message
            }
        }
    }

    fun setStarred(itemId: String, starred: Boolean) {
        val item = item(itemId) ?: return
        if (!isOnline()) { error.value = "Favorites need a connection."; return }
        applyStarred(item.copy(isStarred = starred))
        scope.launch {
            try {
                if (item.isFolder) api.updateFolder(itemId, isStarred = starred) else api.updateFile(itemId, isStarred = starred)
            } catch (e: Exception) {
                applyStarred(item.copy(isStarred = !starred))
                error.value = e.message
            }
        }
    }

    fun delete(itemId: String) {
        if (!isOnline()) { error.value = NeedsConnection().message; return }
        if (trashItems.value.any { it.id == itemId }) {
            val item = trashItems.value.first { it.id == itemId }
            trashItems.update { list -> list.filter { it.id != itemId } }
            scope.launch { runCatching { api.deleteForever(itemId, item.isFolder) }.onFailure { trashItems.update { l -> l + item }; error.value = it.message } }
            return
        }
        val item = item(itemId) ?: return
        allItems.update { l -> l.filter { it.id != itemId } }
        starredItems.update { l -> l.filter { it.id != itemId } }
        recentItems.update { l -> l.filter { it.id != itemId } }
        trashItems.update { it + item.copy(isTrashed = true, modifiedAt = Instant.now()) }
        offline?.remove(itemId)
        scope.launch {
            try {
                if (item.isFolder) api.bulkTrash(emptyList(), listOf(itemId)) else api.bulkTrash(listOf(itemId), emptyList())
            } catch (e: Exception) {
                trashItems.update { l -> l.filter { it.id != itemId } }
                allItems.update { it + item }
                if (item.isStarred) applyStarred(item)
                error.value = e.message
            }
        }
    }

    fun move(itemId: String, target: String?) {
        val item = allItems.value.firstOrNull { it.id == itemId } ?: return
        if (target != null && isDescendant(target, itemId)) return
        if (!isOnline()) { error.value = NeedsConnection().message; return }
        val previous = item.parentId
        allItems.update { l -> l.map { if (it.id == itemId) it.copy(parentId = target) else it } }
        scope.launch {
            try {
                if (item.isFolder) api.bulkMove(emptyList(), listOf(itemId), target) else api.bulkMove(listOf(itemId), emptyList(), target)
            } catch (e: Exception) {
                allItems.update { l -> l.map { if (it.id == itemId) it.copy(parentId = previous) else it } }
                error.value = e.message
            }
        }
    }

    fun restore(itemId: String) {
        val item = trashItems.value.firstOrNull { it.id == itemId } ?: return
        if (!isOnline()) { error.value = NeedsConnection().message; return }
        trashItems.update { l -> l.filter { it.id != itemId } }
        scope.launch { runCatching { api.restoreFromTrash(itemId, item.isFolder) }.onFailure { trashItems.update { l -> l + item }; error.value = it.message } }
    }

    fun emptyTrash() {
        if (!isOnline()) { error.value = NeedsConnection().message; return }
        val snapshot = trashItems.value
        trashItems.value = emptyList()
        scope.launch { runCatching { api.emptyTrash() }.onFailure { trashItems.value = snapshot; error.value = it.message } }
    }

    fun presentationWasSaved(itemId: String, size: Long, modifiedAt: Instant, contentVersion: Long?) =
        applyEverywhere(itemId) { it.copy(size = size, modifiedAt = modifiedAt, contentVersion = contentVersion ?: it.contentVersion) }

    fun reset() {
        listOf(allItems, recentItems, starredItems, sharedItems, trashItems).forEach { it.value = emptyList() }
        error.value = null
    }

    private fun applyEverywhere(itemId: String, transform: (SlideItem) -> SlideItem) {
        for (flow in listOf(allItems, recentItems, starredItems, sharedItems, trashItems)) {
            if (flow.value.any { it.id == itemId }) flow.update { l -> l.map { if (it.id == itemId) transform(it) else it } }
        }
    }

    private fun applyStarred(item: SlideItem) {
        allItems.update { l -> l.map { if (it.id == item.id) it.copy(isStarred = item.isStarred) else it } }
        recentItems.update { l -> l.map { if (it.id == item.id) it.copy(isStarred = item.isStarred) else it } }
        starredItems.update { l ->
            if (item.isStarred) (if (l.any { it.id == item.id }) l.map { if (it.id == item.id) item else it } else listOf(item) + l) else l.filter { it.id != item.id }
        }
    }

    private fun folder(dto: FolderDto) = SlideItem(dto.id, dto.name, SlideItem.ItemType.FOLDER, dto.parentId, modifiedAt = DriveDate.parse(dto.updatedAt) ?: Instant.EPOCH, isStarred = dto.isStarred ?: false)

    companion object { const val RECENT_LIMIT = 50 }
}

/** The account's devices, this one first, and revoking them. */
class DeviceSessionService(private val api: SlidesApi, private val scope: CoroutineScope, private val currentDeviceName: () -> String) {
    val sessions = MutableStateFlow<List<DeviceSession>>(emptyList())
    val isLoading = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)

    suspend fun load() {
        isLoading.value = true
        error.value = null
        try {
            sessions.value = api.sessions(currentDeviceName()).sortedWith(compareByDescending<DeviceSession> { it.isCurrentDevice }.thenByDescending { it.lastUsedAt ?: it.createdAt })
        } catch (e: Exception) {
            error.value = e.message
        } finally {
            isLoading.value = false
        }
    }

    fun revoke(id: String) {
        val before = sessions.value
        sessions.value = before.filter { it.id != id }
        scope.launch { runCatching { api.revokeSession(id) }.onFailure { sessions.value = before; error.value = it.message } }
    }
}
