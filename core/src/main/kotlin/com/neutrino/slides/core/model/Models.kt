package com.neutrino.slides.core.model

import com.neutrino.slides.core.deck.PptxCodec
import java.text.Collator
import java.time.Instant
import java.util.Locale

/** A folder or a presentation in the user's Drive. */
data class SlideItem(
    val id: String,
    val name: String,
    val type: ItemType,
    /** Null is the root of the drive. */
    val parentId: String?,
    val size: Long? = null,
    val modifiedAt: Instant,
    val isTrashed: Boolean = false,
    val mimeType: String? = null,
    val isStarred: Boolean = false,
    val contentVersion: Long? = null,
    /** Reached through `shared-with-me`: owned by somebody else. */
    val isShared: Boolean = false,
) {
    enum class ItemType { FOLDER, FILE }

    val isFolder get() = type == ItemType.FOLDER
    val isPresentation get() = type == ItemType.FILE && isPresentation(mimeType)

    /** `Budget.pptx` reads as "Budget", as the web library shows it. */
    val displayName get() = if (isFolder) name else PptxCodec.strippingExtension(name)

    companion object {
        const val MIME = PptxCodec.MIME_TYPE
        fun isPresentation(mimeType: String?) = mimeType == MIME
    }
}

enum class SlidesSection(val title: String) {
    HOME("Home"), RECENT("Recent"), FAVORITES("Favorites"), SHARED("Shared"), TRASH("Trash");

    val supportsFolderNavigation get() = this == HOME
    val defaultSortOrder get() = if (this == RECENT) SlideSortOrder.NEWEST else SlideSortOrder.NAME_ASCENDING

    val emptyMessage: String
        get() = when (this) {
            HOME -> "No presentations yet. Tap + to create one."
            RECENT -> "Presentations you open or edit will appear here."
            FAVORITES -> "Star a presentation to keep it here."
            SHARED -> "Presentations other people share with you will appear here."
            TRASH -> "Trash is empty."
        }
}

enum class SlideSortOrder(val title: String) {
    NEWEST("Newest First"), OLDEST("Oldest First"), NAME_ASCENDING("Name (A–Z)"), NAME_DESCENDING("Name (Z–A)");

    fun sorted(items: List<SlideItem>): List<SlideItem> {
        val collator = Collator.getInstance(Locale.getDefault()).apply { strength = Collator.SECONDARY }
        return items.sortedWith { l, r ->
            if (l.type != r.type) return@sortedWith if (l.isFolder) -1 else 1
            if (this == NEWEST && l.modifiedAt != r.modifiedAt) return@sortedWith r.modifiedAt.compareTo(l.modifiedAt)
            if (this == OLDEST && l.modifiedAt != r.modifiedAt) return@sortedWith l.modifiedAt.compareTo(r.modifiedAt)
            val byName = collator.compare(l.displayName, r.displayName)
            if (byName != 0) return@sortedWith if (this == NAME_DESCENDING) -byName else byName
            l.id.compareTo(r.id)
        }
    }
}

enum class ShareRole(val title: String) {
    OWNER("Owner"), EDITOR("Editor"), COMMENTER("Commenter"), VIEWER("Viewer");

    val canEdit get() = this == OWNER || this == EDITOR
    val wire get() = name.lowercase()

    companion object {
        fun of(server: String?) = entries.firstOrNull { it.wire == server?.lowercase() } ?: VIEWER
    }
}

/** `/files/{id}/info`: the file as the caller may reach it, with their role. */
data class SlideFileInfo(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val folderId: String?,
    val mimeType: String?,
    val updatedAt: Instant,
    val deletedAt: Instant? = null,
    val yourRole: ShareRole,
    val contentVersion: Long? = null,
) {
    val isLive get() = deletedAt == null
    val isPresentation get() = SlideItem.isPresentation(mimeType)
    val isEditable get() = yourRole.canEdit

    fun asItem() = SlideItem(id, name, SlideItem.ItemType.FILE, folderId, sizeBytes, updatedAt, mimeType = mimeType,
        contentVersion = contentVersion, isShared = yourRole != ShareRole.OWNER)
}

data class DeviceSession(val id: String, val deviceName: String?, val userAgent: String?, val createdAt: Instant, val lastUsedAt: Instant?, val isCurrentDevice: Boolean)
