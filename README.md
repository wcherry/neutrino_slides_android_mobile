# Neutrino Slides for Android

The Android port of `neutrino_slides_ios_mobile`: end-to-end encrypted presentations stored in
Neutrino Drive as `.pptx`, with a slide editor, a presenter (this screen or a second one) and
read-only offline copies. Decks written here open on the web and iOS, and the other way round.
Everything goes through [`wcherry/neutrino`](https://github.com/wcherry/neutrino) (`/api/v1`); the
app has no backend of its own.

- `core/` — plain Kotlin/JVM: the deck model, the `.pptx` reader and writer, layouts, shapes and
  themes, the editor and its undo history, slide geometry, the Drive API client, encrypted
  load/save and offline copies.
- `app/` — the Android app (Jetpack Compose; slides are drawn on a `Canvas`).

## Layout

This repository must sit next to `neutrino_shared_android`, which it builds from source:

```
getneutrino.app/
├── neutrino_shared_android/
└── neutrino_slides_android_mobile/   ← this repo
```

## Build

To install the app on an emulator or phone, see [`INSTALL.md`](INSTALL.md).

Needs JDK 17 and the Android SDK (API 36).

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)
./gradlew :core:test             # the codec against the web's and iOS's files, the editor, services against a fake server
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
```

## Platform registration

- **OAuth client** `neutrino-slides-android` is seeded by `neutrino/migrations/00178_oauth__*`.
  Sign-in fails against a server without it.
- **App config and brand** are `NeutrinoApps.slides` (shared) and `SlidesBrand`
  (`app/.../ui/Components.kt`). The prefs/secrets prefix is `nslide`, the iOS app's. Never change
  or reuse it.

From the emulator, a server on your computer is `http://10.0.2.2:8080`. See
`agent_docs/android-port.md` for decisions, what is verified, and what is left.

## Licence

[MIT](LICENSE)
