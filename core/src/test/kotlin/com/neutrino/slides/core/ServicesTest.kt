package com.neutrino.slides.core

import com.neutrino.slides.core.api.SlidesApi
import com.neutrino.slides.core.deck.PptxCodec
import com.neutrino.slides.core.deck.SlideBackground
import com.neutrino.slides.core.deck.SlideDeck
import com.neutrino.slides.core.deck.SlideFrame
import com.neutrino.slides.core.deck.SlideLayout
import com.neutrino.slides.core.deck.SlideTheme
import com.neutrino.slides.core.deck.SlideTransition
import com.neutrino.slides.core.editor.ResizeHandle
import com.neutrino.slides.core.editor.SlideEditor
import com.neutrino.slides.core.editor.SlideGeometry
import com.neutrino.slides.core.model.SlidesSection
import com.neutrino.slides.core.service.OfflineCopies
import com.neutrino.slides.core.service.SlideContentService
import com.neutrino.slides.core.service.SlidesDriveService
import com.neutrino.shared.core.FakeServer
import com.neutrino.shared.core.api.NeutrinoApps
import com.neutrino.shared.core.crypto.SecretStream
import com.neutrino.shared.core.crypto.FileCrypto
import com.neutrino.shared.core.keys.DeviceKeyCheck
import com.neutrino.shared.core.keys.InMemoryKeyringStore
import com.neutrino.shared.core.keys.KeyManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import okhttp3.MultipartReader
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Executors

/** The services and the editor session against an in-memory server holding real ciphertext. */
class ServicesTest {
    private lateinit var fake: FakeServer
    private lateinit var tmp: File
    private lateinit var api: SlidesApi
    private lateinit var keys: InMemoryKeyringStore
    private lateinit var content: SlideContentService
    private lateinit var offline: OfflineCopies
    private lateinit var drive: SlidesDriveService
    /** The editor belongs to one thread, as it does in the app. */
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + main)
    private val versions = HashMap<String, Long>()
    private var serverDown = false
    /** Runs once, while a save is on its way. */
    private var onAutosave: (() -> Unit)? = null

    @Before
    fun setUp() = runBlocking(main) {
        fake = FakeServer()
        tmp = Files.createTempDirectory("slides").toFile()
        fake.extraRoutes = { r, _ -> route(r) }
        api = fake.client(config = NeutrinoApps.slides) { http, auth -> SlidesApi(http, auth) }
        api.retryPolicy = com.neutrino.shared.core.api.RetryPolicy.NONE
        api.auth.login(fake.email, fake.password)
        keys = InMemoryKeyringStore()
        val check = DeviceKeyCheck(api, keys)
        KeyManager(api, keys, check).provision()
        offline = OfflineCopies(File(tmp, "offline"))
        content = SlideContentService(api, { keys.load(fake.userId) }, check, offline)
        drive = SlidesDriveService(api, content, offline, scope) { !serverDown }
    }

    @After
    fun tearDown() {
        runCatching { fake.shutdown() }
        main.close()
        tmp.deleteRecursively()
    }

    private fun fileJson(id: String) = fake.files[id]!!.let {
        """{"id":"$id","name":"${it.name}","folderId":null,"sizeBytes":${it.blob.size},"mimeType":"${it.mimeType}","isStarred":false,"updatedAt":"2026-01-0${minOf(9, versions[id]?.toInt() ?: 1)}T00:00:00","contentVersion":${versions[id] ?: 1}}"""
    }

    private fun route(r: RecordedRequest): MockResponse? {
        val path = r.requestUrl!!.encodedPath
        Regex("/api/v1/drive/files/([^/]+)/info").matchEntire(path)?.let { m ->
            val id = m.groupValues[1]
            if (id !in fake.files) return fake.status(404)
            return fake.ok(fileJson(id).dropLast(1) + ""","yourRole":"owner"}""")
        }
        Regex("/api/v1/drive/files/([^/]+)/autosave").matchEntire(path)?.let { m ->
            val id = m.groupValues[1]
            onAutosave?.let { onAutosave = null; it() }
            val current = versions[id] ?: 1
            val expected = r.requestUrl!!.queryParameter("expectedContentVersion")?.toLong()
            if (expected != null && expected != current) return fake.status(409).setBody("""{"error":{"code":"CONTENT_VERSION_CONFLICT","message":"expected $expected, found $current"}}""")
            val boundary = r.getHeader("Content-Type")!!.substringAfter("boundary=")
            MultipartReader(r.body, boundary).use { reader -> fake.files[id] = fake.files[id]!!.copy(blob = reader.nextPart()!!.body.readByteArray()) }
            versions[id] = current + 1
            return fake.ok(fileJson(id))
        }
        return null
    }

    private fun editor(id: String) = SlideEditor(drive.item(id)!!, content, scope, autosaveDelayMs = 0)

    @Test
    fun aNewFilesKeyReachesEveryoneTheFolderNames() = runBlocking(main) {
        val agent = com.neutrino.shared.core.crypto.Sodium.boxKeyPair()
        fake.keyRecipients["reports"] = listOf(Triple("pat:t1", "agent", com.neutrino.shared.core.crypto.B64.encode(agent.publicKey)))
        val item = drive.createPresentation("Plan", "reports")
        // The agent's copy opens the file itself.
        val copy = fake.keyRefs[item.id]!!["pat:t1"]!!
        val dek = FileCrypto.openSealedDek(copy.first, agent.secretKey)!!
        assertTrue(content.decrypt(fake.files[item.id]!!.blob, dek).isNotEmpty())
    }

    @Test
    fun aPresentationIsCreatedAsARealEncryptedPptxAndListed() = runBlocking(main) {
        val item = drive.createPresentation("Pitch", null)
        assertEquals("Pitch.pptx", item.name)
        assertEquals(PptxCodec.MIME_TYPE, fake.files[item.id]!!.mimeType)
        assertFalse(PptxCodec.isPackage(fake.files[item.id]!!.blob))
        drive.load(SlidesSection.HOME)
        assertEquals(listOf("Pitch"), drive.items(SlidesSection.HOME).map { it.displayName })
        assertEquals("Click to add title", content.load(item.id).file.slides.single().title)
    }

    private suspend fun open(): SlideEditor = editor(drive.createPresentation("Pitch", null).id).also { it.load() }
    private suspend fun stored(id: String) = SlideDeck.decode(FileCrypto.decryptFile(fake.files[id]!!.blob, content.load(id).dek))

    @Test
    fun editsSaveUnderTheGuardAndAConflictAsksWhoseToKeep() = runBlocking(main) {
        val ed = open()
        assertTrue(ed.isEditable)
        ed.setText(ed.currentSlide!!.elements[0].id, "Plan")
        ed.save()
        assertFalse(ed.hasUnsavedChanges.value)
        assertTrue("saves are NEB1 (#350)", SecretStream.hasNeb1Magic(fake.files[ed.item.id]!!.blob))
        assertEquals("Plan", stored(ed.item.id).slides[0].title)

        // Somebody else saves meanwhile: the next save is refused, and keeping mine overwrites on purpose.
        versions[ed.item.id] = 99
        ed.setNotes("Mine")
        ed.save()
        assertEquals(99L, ed.conflict.value!!.serverVersion)
        assertTrue(ed.hasUnsavedChanges.value)
        ed.save()
        assertEquals("nothing is sent while it is undecided", "", stored(ed.item.id).slides[0].notes)
        ed.keepMine()
        ed.save()
        assertNull(ed.conflict.value)
        assertEquals("Mine", stored(ed.item.id).slides[0].notes)

        versions[ed.item.id] = 200
        ed.setNotes("Lost")
        ed.save()
        ed.reload()
        assertEquals("theirs is there instead", "Mine", ed.currentSlide!!.notes)
        assertFalse(ed.hasUnsavedChanges.value)
        assertNull("and it is a fresh start", ed.undoName.value)
    }

    @Test
    fun anEditWhileASaveIsOnItsWayIsStillUnsaved() = runBlocking(main) {
        val ed = open()
        ed.setNotes("first")
        onAutosave = { runBlocking(main) { ed.setNotes("second") } }
        ed.save()
        assertTrue(ed.hasUnsavedChanges.value)
        assertEquals("first", stored(ed.item.id).slides[0].notes)
        ed.save()
        assertEquals("second", stored(ed.item.id).slides[0].notes)
    }

    @Test
    fun slidesAreAddedMovedAndDeletedWithUndo() = runBlocking(main) {
        val ed = open()
        assertFalse(ed.canDeleteSlide)
        ed.deleteSlide()
        assertEquals("the last one stays", 1, ed.slides.size)
        ed.applyTheme(SlideTheme.BUILT_IN.first { it.name == "Midnight" })
        ed.addSlide()
        assertEquals(1, ed.slideIndex.value)
        assertEquals("a new slide is in the deck's theme", SlideBackground.color("#0f172a"), ed.currentSlide!!.background)
        ed.applyLayout(SlideLayout.all.first { it.id == "title-content" })
        assertEquals("a title can be read in a dark theme", ed.deck.value!!.theme.textColor, ed.currentSlide!!.elements[0].style.color)
        ed.setNotes("late", ed.slides[0].id)
        assertEquals("notes go to the slide they were typed on", listOf("late", ""), ed.slides.map { it.notes })
        assertEquals(1, ed.slideIndex.value)
        ed.setTransition(SlideTransition.CUBE)
        ed.duplicateSlide()
        assertEquals(3, ed.slides.size)
        assertEquals("copies have names of their own", 0, ed.slides[1].elements.map { it.id }.intersect(ed.slides[2].elements.map { it.id }.toSet()).size)
        val copy = ed.currentSlide!!.id
        ed.moveSlide(0)
        assertEquals(copy, ed.slides[0].id)
        assertEquals(0, ed.slideIndex.value)
        ed.undo()
        assertEquals("the slide it moved is on screen again", 2, ed.slideIndex.value)
        ed.deleteSlide()
        assertEquals(1, ed.slideIndex.value)
        repeat(20) { ed.undo() }
        assertEquals(1, ed.slides.size)
        assertEquals("Default", ed.deck.value!!.theme.name)
        assertNull(ed.undoName.value)
        assertEquals("Apply Theme", ed.redoName.value)
        repeat(20) { ed.redo() }
        assertEquals(listOf("fade", "cube"), ed.slides.map { it.transition })
    }

    @Test
    fun elementsAreAddedStyledAndArranged() = runBlocking(main) {
        val ed = open()
        ed.addShape("heart")
        val heart = ed.selectedElement!!
        assertEquals("heart", heart.shape)
        ed.setLook("Fill", "fill" to "#ff0000", "strokeWidth" to 4)
        assertEquals("#ff0000", ed.selectedElement!!.fill)
        ed.setStyle("Bold", "bold" to true)
        assertEquals("a shape has no text to make bold", "Fill", ed.undoName.value)
        ed.arrange(forward = false, allTheWay = true)
        assertEquals(heart.id, ed.currentSlide!!.elements[0].id)
        ed.arrange(forward = true)
        assertEquals(1, ed.currentSlide!!.elements.indexOfFirst { it.id == heart.id })
        ed.duplicateElement()
        assertEquals(heart.frame!!.offset(2.5, 2.5), ed.selectedElement!!.frame)
        ed.deleteElement()
        assertNull(ed.selectedElement)

        ed.addText()
        ed.setFontSize(500.0)
        assertEquals(144.0, ed.selectedElement!!.style.fontSize, 0.0)
        ed.setStyle("Highlight", "backgroundColor" to "#fef3c7")
        ed.setStyle("Highlight", "backgroundColor" to null)
        assertNull(ed.selectedElement!!.style.backgroundColor)
        ed.nudge(500.0, 0.0)
        assertEquals("it stays on the slide", 100.0, ed.selectedElement!!.frame!!.maxX, 0.0001)

        ed.addLine("triangle")
        val line = ed.selectedElement!!
        ed.setFrame(line.id, SlideFrame(10.0, 10.0, 40.0, 20.0))
        assertEquals(listOf(10.0, 50.0), ed.selectedElement!!.let { listOf(it.x1, it.x2) })
        ed.save()
        assertEquals("all of it is in the file", ed.deck.value!!.json, stored(ed.item.id).json)
    }

    @Test
    fun withTheServerUnreachableTheLastCopyOpensReadOnly() = runBlocking(main) {
        val ed = open()
        ed.setNotes("Tokyo")
        ed.save()
        assertFalse(String(offline.copy(ed.item.id)!!.ciphertext, Charsets.ISO_8859_1).contains("Tokyo"))
        // Unreachable, as a phone with no signal finds it: nothing is listening.
        val offlineEditor = editor(ed.item.id)
        serverDown = true
        fake.shutdown()
        offlineEditor.load()
        assertNotNull(offlineEditor.loadError.value, offlineEditor.offlineCopyAt.value)
        assertFalse(offlineEditor.isEditable)
        assertEquals("Tokyo", offlineEditor.currentSlide!!.notes)
        offlineEditor.setNotes("no")
        assertEquals("Tokyo", offlineEditor.currentSlide!!.notes)
    }

    @Test
    fun duplicateCarriesEverything() = runBlocking(main) {
        val ed = open()
        ed.setNotes("keep me")
        ed.save()
        val copy = drive.duplicate(ed.item.id)
        assertEquals("Pitch copy.pptx", copy.name)
        assertEquals("keep me", content.load(copy.id).file.slides[0].notes)
    }

    @Test
    fun draggingAndResizing() {
        val frame = SlideFrame(20.0, 20.0, 30.0, 20.0)
        assertEquals(SlideFrame(22.5, 20.0, 30.0, 20.0), SlideGeometry.drag(frame, 3.0, 0.4, 2.5))
        assertEquals("it stays on the slide", SlideFrame(70.0, 0.0, 30.0, 20.0), SlideGeometry.drag(frame, 90.0, -90.0, 0.0))
        assertEquals("the other edge stays", 50.0, SlideGeometry.resize(frame, ResizeHandle.TOP_LEFT, 90.0, 0.0, 0.0).maxX, 0.0)
        assertEquals(2.0, SlideGeometry.resize(frame, ResizeHandle.LEFT, 90.0, 90.0, 0.0).w, 0.0)
        assertEquals("a side moves one way", 20.0, SlideGeometry.resize(frame, ResizeHandle.RIGHT, 5.0, 90.0, 0.0).h, 0.0)
        assertEquals(listOf(50.0), SlideGeometry.guides(SlideFrame(35.2, 0.0, 30.0, 10.0), emptyList()).vertical)
        assertEquals(listOf(20.0), SlideGeometry.guides(SlideFrame(20.5, 70.0, 5.0, 5.0), listOf(frame)).vertical)
    }
}
