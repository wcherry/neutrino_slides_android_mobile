# CLAUDE.md — Neutrino Slides for Android

Part of the Neutrino platform — read the root `../CLAUDE.md` coupling rules first. This is the
Android port of `neutrino_slides_ios_mobile`, built on `../neutrino_shared_android` (consumed by
local path through `includeBuild`, unversioned — a change there reaches this app and every other
Android app at once). Its OAuth client id is `neutrino-slides-android`
(`neutrino/migrations/00178_oauth__*`); its prefs/secrets prefix is `nslide`. Never change or
reuse either.

- Build with JDK 17: `export JAVA_HOME=$(/usr/libexec/java_home -v 17)`.
- Put logic in `:core` (JVM-tested), not `:app`. Every edit goes through `SlideEditor`, which
  records it for undo and autosaves it; the canvas only draws and reports gestures.
- The file is `.pptx`, a wire format shared with the web and iOS. The codec is
  `core/.../deck/{PptxReader,PptxWriter}.kt`, a port of the web's `lib/ooxml/pptx/`; the format is
  described in `neutrino/agent_docs/pptx-format.md`. Change the web first, then iOS and this app.
  The three apps test against each other's files: `FIXTURES=<folder> ./gradlew :core:test
  --rerun-tasks` writes `android-deck.pptx`, which goes to the web's and iOS's fixtures.
- Elements and slides wrap the web's JSON (`SlideElement(json)`), so fields and kinds this app does
  not know go back into the file as they came. Never rebuild one from the fields you know.
- When iOS and the web disagree, the web wins.
- Deck bodies are E2EE through the shared code — never add crypto here.
- A composable that reads editor state must get it as a parameter. The editor object never
  changes, so Compose skips a child that reads `editor.something` itself.
- Everything on the canvas is also a TalkBack node with move and delete actions. A new gesture
  needs an action there too.
- Status, decisions and what is left: `agent_docs/android-port.md`.
