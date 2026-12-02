# LightOS IV

A quiet Android home screen. Native Kotlin and Jetpack Compose, registered as a real `HOME`
launcher: a few words instead of a grid of icons, a search line that answers on the phone
in the same frame, and an assistant that can act through real Android tools when you ask it
to.

It rests until touched, does what you picked up the phone for, then gets out of the way.
Nothing on it counts, scores or tries to bring you back. Where Gemini helps you do more on
your phone, LightOS helps you need it less: it shows who's waiting on you and lets you answer
them without opening the apps built to keep you there.

Design rules live in [`DESIGN.md`](DESIGN.md), which is the source of truth for how
everything looks, moves and reads. This README covers what the app does and how it's
built.

## What it does

### Home

- **Words, not icons.** Up to seven words a page, three pages, chosen at first from what's
  installed (Phone, Messages, Maps, Camera, plus LightOS's own Notes and Focus). Long-press
  a word to change, rename, reorder or remove it.
- **Clock, date and a live Focus line**, each optional. Tap the date for Today, the time for
  your alarms.
- **Swipe a word right** for up to three actions in its place: the app's own Android
  shortcuts (favorite contacts in Phone, "New message"), or what a LightOS tool can do.
- **Swipe up** for the next page, then the app list. **Touch the side edge** for a
  letter index beside your thumb, on home or in the list.
- **Who's waiting** (off by default): "Ana wrote" under the date, names only, never a count.
- **Pause first** (off by default, per app): "Open Maps?" with **Not now** and **Open**.
  No timer, no reason asked, no record kept.

### Search or ask

Everything below is resolved **on the phone, on every keystroke**, with no network
(`command/`):

- apps, by their name or the name you gave them on home, tolerating a small slip
- phone settings pages
- sums and unit conversions
- web addresses and phone numbers
- directions and nearby places
- searches inside apps that accept them
- notes (`note …`) and focus timers (`focus 25`, "set a timer for 10 minutes")
- replies to someone waiting: `tell ana on my way` becomes **Reply to Ana**, sent through
  the app she wrote in once you confirm it

**Online answers happen only on a tap or Enter**, and only the subject is sent:

- **Wikipedia** for people, places and things. A short description, then a few sentences,
  and "Read more on Wikipedia". A name with several meanings offers the likeliest few.
- **Open-Meteo** for weather, for a place you typed (never your location).
- **Brave Search** for web results, with your own Brave API key (Settings → Web results).

Anything without a sure answer goes to the assistant if it's set up, or to the web.

### The assistant

A tool-calling agent: it gets your request, the time and a few phone details, decides which
tools to use, runs them, and replies in a sentence. It's stopped after a fixed number of
steps.

- **Claude by default**, through Anthropic's Java SDK (`agent/ClaudeAgent.kt`) and your own
  API key from Claude Console. The key is only ever sent to `api.anthropic.com`. Claude
  sign-in tokens from a Claude plan aren't accepted, because Anthropic doesn't allow other
  apps to use them.
- **Any OpenAI-compatible service** also works (`agent/LlmClient.kt`, `agent/Agent.kt`):
  OpenAI, OpenRouter, Groq and so on, over HTTPS. Plain `http://` is allowed only for a
  server running on the phone itself (`localhost`, `127.0.0.1`, or `10.0.2.2` in the
  emulator).
- **23 tools** (`agent/tools/`): list, search and open apps; customize home; focus timer;
  take and list notes; today's calendar; open the dialer; call; text; directions; web results;
  torch; device status; change surface; read aloud; **find a contact; read what's waiting;
  reply through the app it came from; control what's playing; Wikipedia; the weather.**
- **Calls, texts and replies always ask first**, in a sheet that shows the exact message and
  who it goes to: "Call Ana López?" when the number is one of your contacts.
  The app asks, not the model. **Stop** halts the agent mid-turn, and anything cut off part way is
  reported as possibly not done.

### Waiting for you

With notification access (Settings → Today → Messages), Today shows **Waiting for you**: each
person who wrote, by name, with their last words, the app and when. **Reply** answers in
place through the app's own notification, as Android's inline reply does, so you never see
the chat list. Apps are named once ("Also from Bank and Uber"), never counted. Anything
ongoing, like music, calls, navigation and downloads, is left out. Notifications are read on
the phone, kept only in memory, and never dismissed or marked read (`inbox/`).

### Today, Notes, Focus

- **Today** is the daily report: a greeting, one true sentence about the day, who's waiting
  for you, today's calendar, your rituals and your latest note. It can open by itself once each morning and
  evening (off until you turn it on).
- **Rituals** are small habits of your own, up to seven, each tied to something you already
  do ("After I pour my coffee"). A week of dots, no streaks or percentages.
- **Notes** is a plain notebook. Unfinished notes are kept until saved or canceled, and notes
  can be exported from Settings.
- **Focus** is a timer that shows on home and chimes when it ends. No history.

### Surfaces

Five complete palettes, every text color checked for contrast: **Matte** (default), **OLED**,
**Glass** (your wallpaper behind a dark scrim), **Paper** and **Amber**. Type is Public Sans
for the interface and Newsreader for reading, both bundled in the APK.

## Privacy and data

- Nothing leaves the phone unless you tap or press Enter: the assistant, Wikipedia,
  Open-Meteo and Brave each get only what that request needs.
- API keys (assistant and Brave) are encrypted with an Android Keystore key and kept in the
  no-backup folder, so they're never backed up or copied to another phone
  (`data/SecretStore.kt`). **Turn off assistant** removes the key.
- Saved data that can't be read is set aside, never overwritten, and one damaged item never
  costs the rest (`data/SafeStore.kt`).
- Today's calendar is read when Today opens and kept only in memory. So are notifications,
  which are read only once you allow it, and contacts, which are read only when you ask the
  assistant to reach someone or a call or text is being confirmed.
- Network: HTTPS only, except a model server on the phone
  (`res/xml/network_security_config.xml`).

## Architecture

```
app/src/main/java/com/lightos/iv/
  MainActivity.kt         the single HOME activity
  LightOsApp.kt           Application: repositories and the tool set
  LightOsViewModel.kt     central state: layers, search, assistant, confirmations, Focus
  LightOsRoot.kt          the root of the UI
  FocusController.kt      the Focus timer and its chime
  PauseScreen.kt          Pause first
  CrashLog.kt             writes crashes to Downloads/LightOS-crash.txt
  agent/                  ClaudeAgent (Anthropic SDK), Agent + LlmClient (OpenAI-compatible),
                          system prompt, tool interface, and tools/ (the 17 tools)
  answers/                Wikipedia, Open-Meteo and Brave Search
  inbox/                  the notification listener, what's waiting (in memory only),
                          replies through apps' own notifications, and media controls
  command/                the on-device search: Resolver, app index and search,
                          completion, math, conversions, destinations, replies, the command panel
  data/                   settings, notes, rituals, apps, calendar, device state,
                          contacts, the daily report, SafeStore and SecretStore
  design/                 DESIGN.md in code: palette, type, motion, layers, components
  drawer/                 the app list and the edge index
  home/                   home pages, words, search placement, sheets
  settings/               the Settings screen
  tools/                  Notes, Focus and Today screens
```

Stack: Kotlin 2.0.21, AGP 8.7.3, Gradle 8.11.1, Compose BOM 2024.12, Material 3, DataStore,
OkHttp, kotlinx.serialization, Anthropic Java SDK 3.3.0. minSdk 26, target and compile SDK 35.

## Build

Every push builds on GitHub Actions (`.github/workflows/build.yml`): unit tests, then a
signed release APK uploaded as the `LightOS-IV-apk` artifact. Builds are signed with one
stable key, so each new APK installs over the last without losing data.

```
gh run download <run-id> -R marcosrrez/LightOS-IV -n LightOS-IV-apk
```

Locally, use Android Studio, or Gradle 8.11 with JDK 21 (newer JDKs are too new for this
Gradle). Local builds sign with the same key when `~/.lightos/keystore.properties` exists,
and fall back to the debug key otherwise. `build-apk.sh` sets up a Mac from scratch (JDK,
Android SDK) and builds a debug APK.

```
./gradlew :app:testReleaseUnitTest   # or `gradle …` without a wrapper
./gradlew :app:assembleRelease
```

> The Gradle wrapper jar isn't committed. Run `gradle wrapper` once, or let Android Studio
> create it.

### Tests

About 270 unit tests under `app/src/test/`, run with Robolectric. They cover the on-device
search, math, answers parsing, the daily report, rituals, safe storage and the Claude agent.
`ScreensTest` draws the screens with Roborazzi at several text sizes and surfaces. CI keeps
the pictures as the `screens` artifact. Look at them before shipping: a passing test only
means the screen could be drawn.

## First run

1. Install the APK, press **Home**, and choose **LightOS** as the default home app.
2. Swipe up for all apps. Tap **Search or ask** to open apps, save a note (`note …`), start
   focus (`focus 25`) or do math.
3. For the assistant: Settings → Assistant, then add an API key from Claude Console. To use
   another service, change the address and model.
4. Allow calendar, phone and SMS access in Settings when you want Today or the assistant to
   use them.

## Status and caveats

Version 10.27. This is a personal project that's used daily, but it hasn't been audited.
Don't hand it to other people as a finished product.

- **Replies depend on the app.** Most messaging apps take a reply from their notification;
  a few don't offer one, and then LightOS opens the conversation instead.
- **No voice input** of its own; the keyboard's microphone works.
- **Replies aren't streamed.** The assistant answers when its turn is done.
- **Local models** have to run on the phone itself. A server elsewhere on your network needs
  HTTPS.

## Why this exists

The predecessor, `LightOS-V3`, was an HTML page in a WebView with a regex intent matcher.
This version is native, because a launcher needs real system APIs, and its assistant is a
real agent, because "do what I mean" needs reasoning, while everything that doesn't is
answered instantly on the phone.
