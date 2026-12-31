# Neutrino Slides for Android — port notes and handoff

**Started:** 2026-12-30. **Status:** the iOS Slides editor and presenter, less the parts listed under
"Not ported". Run on an Android 14 emulator against a real local server. Never yet run on a physical
device, a real TV or projector, or the hosted server.

## 1. Decisions

| Decision | Why |
|---|---|
| Kotlin + Jetpack Compose, `minSdk 26`, `targetSdk 36`; `:core` is plain JVM, `:app` is Android | As the other Android apps. |
| The file is `.pptx`, under secretstream with a per-file DEK | What the web and iOS store; `neutrino/agent_docs/pptx-format.md`. |
| The codec lives in this repo, not in `neutrino_shared_android` | No other Android app reads decks. |
| Models are thin wrappers over the web's JSON | Anything this app does not know round-trips untouched. |
| Text is edited in a dialog, not on the canvas | Works with every keyboard, large text and TalkBack. The slide shows the result at once. |
| A line is dragged by its two ends | As on the web; a box around a line is hard to grab. |
| Themes come from `GET /slides/themes`, with the built-in ones as a fallback | The web's list. |
| New text takes the theme's text colour unless someone picked a master colour | The usual dark title can't be read on a dark theme. Fixed on the web and iOS at the same time. |
| Autosave guarded by `expectedContentVersion` | A 409 offers "Use Theirs / Keep Mine" instead of overwriting another device's save. |
| Offline: every opened deck's ciphertext and sealed key are kept | Opens **read-only** when the server can't be reached, and can be presented. |
| A second display gets a `Presentation`; the phone becomes the console | Next slide, notes, timer. Unplugging it carries on presenting on the phone. |
| OAuth client `neutrino-slides-android`, migration `00178` | **Sign-in fails against any server without it.** |

## 2. What is ported

- sign-in/registration, key setup, pairing, recovery kit, key code, app lock
- browser: My Drive, Favorites, Shared, Recent, Trash, folders, sort; create, rename, duplicate, move, star, trash, restore, delete
- editor: text boxes, 31 shapes, lines and arrows; move, resize, snapping guides; fill, outline, text styles, lists; order; layouts, themes, backgrounds, transitions; speaker notes; add, duplicate, move and delete slides; undo/redo
- presenter with transitions, notes, timer and a second screen
- offline copies, Send a Copy, links `/open/slide/<id>`

**Not ported:** sharing, version history, adding a picture (pictures already in a deck are shown and
kept), the preview picture in Drive, pinch zoom, live editing with other people.

## 3. What is verified (2026-12-30)

- `./gradlew :core:test`: 27 tests. The codec reads files written by the web and iOS; a deck written
  here has the same slide XML as iOS writes, passes the Office schema validator, and is read by the
  web's and iOS's own tests.
- `:app:lintDebug` with no errors, `:app:assembleDebug`, `:app:assembleRelease`.
- On the emulator (Pixel 3a image, API 34) against a local server with migration 00178: registering,
  creating a deck, adding, resizing and colouring a shape, editing text, theme, layouts, notes,
  presenting on the phone and on a simulated second display, unplugging it, reopening after a
  restart, and the read-only offline copy.
- The same deck opened and edited in the web app, then reopened here with those edits.

**Release build:** the minified app, on the emulator against a local server, registered, made its key, then made a presentation and saved it.

**Not verified:** a physical phone, a real TV or projector, TalkBack by ear, app lock with
biometrics, links (they need `assetlinks.json` served), two devices saving at once through the UI
(tested in `:core`), a very large deck.
