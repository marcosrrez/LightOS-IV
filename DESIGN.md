# LightOS design system

LightOS is a quiet instrument: a home screen that rests until touched, responds instantly,
and does real work when asked. This document is the source of truth. Code implements it in
`app/src/main/java/com/lightos/iv/design/`. If the code and this document disagree, one of
them is a bug.

---

## 1. Principles

1. **Still at rest.** Nothing moves, blinks, badges or counts on the home screen unless the
   owner asked for it (a running focus timer is the only live element).
2. **Words, not icons.** Apps and tools are named, never pictured. Type does the work color
   and imagery do elsewhere.
3. **Instant before intelligent.** Anything that can be answered on the device is answered
   in the same frame. The assistant handles only what needs reasoning, and says when it is
   thinking.
4. **One thumb.** Everything you touch often lives in the lower 60% of the screen. The top
   is for reading (time, date, status). Tapping the time or date is only a shortcut: Today
   always has a lower way in.
5. **Physically honest.** Anything you drag follows your finger 1:1 and settles with a
   spring that keeps your release velocity. Nothing teleports. Every gesture can be
   abandoned halfway.
6. **True.** Never show sample or invented data as the owner's. Empty states say what will
   appear and how to add it.
7. **Asks before it acts.** Calls, texts, and anything that costs money or can't be undone
   need a confirmation with the exact number and message shown in full, and the person when
   LightOS knows who it is. Only a real phone number is ever asked about. Stop
   means nothing further runs.
8. **On your terms.** LightOS helps the owner do what they picked up the phone for, then
   gets out of the way. Anything that limits use is their own choice, never blocks them,
   and never scores, counts or scolds. Nothing here tries to bring them back.
9. **Never loses what's yours.** Saved data that can't be read is set aside before anything
   is written, and one unreadable item never costs the rest. Unfinished notes and forms
   are kept until they're saved or canceled, and never reopen by themselves. An API key
   that isn't saved yet stays only in memory. A failed read is never shown as empty. Say "saved" or "exported"
   only when it's true. Secrets are encrypted and never backed up.

---

## 2. Surfaces (color)

A surface is a complete palette. Components never use literal colors; they read roles.

### Roles

| Role | Use |
|---|---|
| `ground` | Window background. |
| `raised` | Sheets and the command panel, one level above ground. |
| `ink` | Primary text and the clock. |
| `inkSoft` | Secondary text: dates, metadata, inactive words. ≥ 7:1 on ground and raised (Glass ground ≥ 4.5:1). |
| `inkFaint` | Hints, placeholders, unavailable rows, and the outlines of controls: choices, swatches, fields at rest, sheet handles. ≥ 4.5:1 on ground and raised. |
| `rule` | Dividers only. Too faint to outline a control. |
| `press` | Overlay while a control is held. |
| `scrim` | Behind sheets. |
| `signal` | The single accent. Only for *live* state: a running timer, the assistant working, a listening microphone. Never decorative. |
| `danger` | Only the button that confirms a delete. First steps, warnings and errors are `ink`. |
| `onInk` | Text and marks on anything filled with `ink` or `danger`: `ground`, or `raised` on Glass. |
| `drawer` | Behind the app list: `ground`, or black at 62% on Glass. |

### The five surfaces

| Surface | ground | raised | ink | inkSoft | inkFaint | signal |
|---|---|---|---|---|---|---|
| **OLED** | `#000000` | `#121211` | `#F2EFE8` | `#B8B5AE` | `#858279` | `#FFB547` |
| **Glass** | wallpaper + 64% black scrim | `#141413` | `#FFFFFF` | `#FFFFFF` @ 88% | `#FFFFFF` @ 78% | `#FFD08A` |
| **Paper** | `#F2F0EB` | `#FBFAF7` | `#141413` | `#4C4A46` | `#6A6761` | `#A34A07` |
| **Amber** (night reading) | `#EFE0C0` | `#F6EAD0` | `#1F1810` | `#54452F` | `#69593F` | `#9A3E0A` |
| **Matte** (default) | `#161615` | `#20201E` | `#E6E2D8` | `#B5B1A7` | `#8D8980` | `#E8A33D` |

`rule` is `ink` at 12%; `press` is `ink` at 8%; `scrim` is ground-tinted at 60% (black at
60% on dark surfaces, `#2A2416` at 35% on Paper and Amber), so a sheet never drops a black
curtain over cream. On Paper and Amber what's behind also fades to 60% with the sheet.

All pairs are verified: `ink` ≥ 13:1, `inkSoft` ≥ 7:1, `inkFaint` ≥ 4.5:1 and `signal` ≥ 5:1 on
`ground` in every solid surface. `inkSoft` and `inkFaint` hold on `raised` too. Glass is checked
against a pure white wallpaper, where every text role still passes 4.5:1.

Glass text gets a soft shadow (`0, 1dp, 3dp, black @ 35%`) so it stays legible on any
wallpaper. No other surface uses shadows. `raised` is solid on every surface, Glass included: nothing
behind a sheet or the command panel shows through its text.

---

## 3. Type

Two families, bundled in the APK (never loaded from the network):

- **Public Sans** (variable, 100–900): everything in the interface.
- **Newsreader** (variable, optical size): reading and key moments: notes, Today's greeting and
  sentence, online answers and Pause first. Never settings or controls.

There is no monospace face. Only the Focus timer and its countdown (`timer`, `captionCount`)
use tabular figures (`tnum`), so digits don't jitter. A time's colon is drawn 0.115em higher to sit
midway, without changing its line (`TimeText`), which
Android draws about 71dp tall because the face needs it, with 0.02em more room beside it on home. The timer is drawn 0.09em to the left, so it
lines up with its label. The home clock changes once a
minute, so it uses natural figures, which are better spaced; `timer` is its tabular twin.

### Scale

| Token | Family / weight | Size / line | Tracking | Use |
|---|---|---|---|---|
| `clock` / `timer` | Sans 300 (`timer`: tnum) | 60 / 64 | −0.035em | Home clock. |
| `word` | Sans 400 | 32 / 40 | −0.022em | Home words. |
| `title` | Sans 500 | 24 / 30 | −0.015em | Screen titles. |
| `item` | Sans 400 | 19 / 26 | −0.01em | Drawer rows, list rows. |
| `body` | Sans 400 | 16 / 24 | −0.005em | Running text, assistant replies. |
| `label` | Sans 500 | 14 / 20 | 0 | Actions, field text, metadata. |
| `caption` (`captionCount`: tnum) | Sans 400 | 12.5 / 16 | +0.01em | Dates, timestamps, hints. |
| `display` | Newsreader 400, opsz 48 | 36 / 42 | −0.01em | Today greeting. |
| `reading` | Newsreader 400, opsz 16 | 18 / 28 | 0 | Note bodies. |

Rules:
- Sentence case everywhere. No ALL CAPS, no letter-spaced labels.
- At most two sizes visible in any one region, or three in a row with a description and a
  state.
- Weight contrast comes from 300/400/500 only. 600–800 are bundled solely for Android's
  bold text setting, which adds 300 to every weight; bold is always drawn, never faked.
  With it on, `body`, `label` and `caption` get up to a full bold (700), never more. Larger text is drawn
  lighter so the hierarchy holds: 450 for the clock, 550 for `word`, `item` and `reading`,
  600 for `title` and `display`.
- Respect the system font scale; layouts must survive 1.3× without clipping.

---

## 4. Space and shape

**Grid:** 4dp base. Steps: `4, 8, 12, 16, 24, 32, 48, 64`.

| Token | Value | Use |
|---|---|---|
| `gutter` | 28dp | Side margin on home and drawer. |
| `gutterTool` | 24dp | Side margin on tool screens. |
| `rowHeight` | 56dp | Minimum tap row (home words, drawer rows, actions). |
| `wordGap` | 4dp | Space between home words, inside the 56dp row. |

**Shape:** only two radii.
- `sheet`: 28dp, top corners of bottom sheets.
- `pill`: fully round, for the one filled primary action in a sheet.

Everything else is square or uses no container at all. Separation comes from space first,
then a `rule`. Cards are not used.

---

## 5. Motion

All motion comes from four tokens. Nothing animates for decoration.

| Token | Definition | Use |
|---|---|---|
| `spring.move` | damping 0.86, stiffness 380 | Drawer, sheets, anything dragged and released. |
| `spring.snap` | damping 0.92, stiffness 900 | Small state changes, press release. |
| `fade.fast` | 120ms, standard decelerate | Hints, placeholders, whispers out. |
| `fade.base` | 220ms, emphasized decelerate `(0.05, 0.7, 0.1, 1)` | Screen content in. |

Behaviors:
- **Press:** on touch-down, scale to 0.97 and ink to 64% within 60ms; on release, return
  with `spring.snap`. A press that turns into a scroll cancels without firing.
- **One motion:** the drawer, tools, command panel and sheets share one model
  (`design/Layer.kt`). A full-screen layer's surface fades up in place while its content
  rises through 42% of the screen height. Home recedes behind every layer the same way.
- **Drag:** content tracks the finger 1:1. On release, the target is chosen by position
  *and* velocity (a quick flick commits even from 10% travel); the spring starts at the
  release velocity. A moving layer can be caught and reversed.
- **One gesture, carried through:** a swipe that opens the drawer carries on into the
  list. A pull that reaches the top of a list carries on into closing its layer.
- **Back:** Android's back gesture previews the layer closing and can be abandoned.
- **Leaving and arriving:** opening an app moves nothing in LightOS, and coming home finds
  the words already there. Android animates the trip; LightOS never animates over it.
- **Draw, don't recompose:** values that change every frame are read only in layout or
  draw. Springs settle within a pixel of their target while opening.
- **Small changes:** a ritual's ring fills from its center, then its check is drawn. Choices,
  swatches and field underlines use `spring.snap`, and state words `fade.fast`. "Done today"
  and the assistant's form open downward from their row. Words and rituals slide by
  `spring.move` only when the owner moves them, never when a width or the minute changes.
- **Reduced motion** (system setting): followed as it changes. Nothing slides or scales,
  sheets and presses included. Springs become short fades, which Android may make instant.
- **Allowed exceptions:** the 60ms press, and the slow pulse while the assistant or a lookup
  works.

---

## 6. Haptics

Four moments only, using the system's own effects (which honor the owner's haptic setting):

| Moment | Effect | When |
|---|---|---|
| **Tick** | `CLOCK_TICK` (`SEGMENT_FREQUENT_TICK` on Android 14+) | The edge index reaches a letter, once it's clear the touch is for it; a page turns. |
| **Commit** | `CONFIRM` (Android 11+) / `VIRTUAL_KEY` | Once it has worked: something outside LightOS opens, a note is saved, Focus starts, a ritual is done, or a confirmed call or text goes out. |
| **Hold** | `LONG_PRESS` | A long-press opens a sheet, on empty home too. |
| **Reject** | `REJECT` (Android 11+) / `LONG_PRESS` | What was just tapped didn't work. The reason is always shown too. |

Commit and Reject come from the result (`vm.feels`), never from the tap, so each is felt once
and Pause first is silent until **Open**. Drags are silent: their motion is the answer.
Taps that only navigate inside LightOS get no haptic. Silence is the default.

---

## 7. Layout of the home screen

```
┌──────────────────────────────┐
│            9:41              │  clock (optional: show / hide)
│    Wednesday, November 18    │  date (optional: show / hide)
│     Focus · 18 min left      │  live line (optional: show / hide when live), or
│                              │  "Ana wrote" (off until turned on), never both
│                              │
│            Phone             │  up to seven words a page, three pages,
│          Messages            │  aligned Center (default), Left, or
│            Notes            •│  Right; placed Vertically at Center
│            Focus            ◦│  (default), Lower, or Top
│            Maps              │
│            Music             │
│                              │
│        Search or ask         │  search, as the owner likes it; the bottom row is always tappable
└──────────────────────────────┘
```

With more than one page, dots sit on the right edge: filled for this page, rings for the
others. They follow the turn and can't be tapped. With one page there are none. The clock
and command line stay still while the words turn between them.

Gestures on home:
- **Swipe up**: the next page. On the last page, or the only one, the app drawer follows
  the finger, then the same swipe scrolls its list. One swipe turns at most one page, and
  a swipe that turned a page never opens the drawer.
- **Swipe a word right**: it slides away with the finger and up to three actions take its
  place: the app's own Android shortcuts, or what a LightOS tool can do right away. An app
  with no shortcuts offers App info and Edit. They're set in `body`, each takes the width
  it needs, and only the longest is shortened when they don't all fit. Swipe back, tap elsewhere or go back to
  return. Only one word shows its actions at a time.
- **Touch either side edge**, with whichever hand: home recedes and the letters and the
  names under each appear beside the thumb. They always show on the rail's side; the other
  edge is only another place to start. Let go to keep them, tap one to
  open it, tap or swipe elsewhere to return. It works the same way in the drawer.
- **Swipe down**: the previous page. On the first page, the system notification shade.
- **Tap search (or the bottom row)**: the command panel opens with the keyboard.
- **Hold the search icon, then drag**: it lifts with the Hold haptic, follows the finger and
  stays where it's let go. Until it's held, a swipe that starts on it is home's. Letting go
  after a hold never searches.
- **Tap the top row** (or the date): Today, the daily report, as the bottom row opens search.
  The row sits behind the header and words, so they keep their own taps. **Tap the time**: your alarms.
- **Long-press a word**: its sheet (change, rename, reorder, remove).
- **Long-press empty space**: the home sheet (surface, layout, add a word, Today, settings).
- **Home button**: closes everything and returns to the first page. So does coming back
  from an app.

### Pause first

The owner can ask to be asked before an app opens. It's off for every app until they turn
it on, in the app's sheet or its word's.

- "Open Maps?" with **Not now** and **Open**: there at once, and drawn the same. No wait,
  no reason, no record. **Not now** goes home. Back returns to where they were.
- Every way LightOS opens another app goes through `unlessPaused`: words, swipe actions,
  search, links, the app list, the home time and the assistant. New ones must too. A phone
  call the owner has just confirmed doesn't ask again. It can't see apps
  opened from notifications, recents or other apps, and doesn't ask for access that would.

### Search

- **On the phone, on every keystroke:** apps (by either name, with "open" or "take me to",
  and with a small slip when nothing else matches), phone settings, sums, conversions,
  web addresses, phone numbers, directions, nearby places, and searches inside apps that
  accept them. Anything that could open more than one way shows each way.
- **Equal matches** go to what's on home, in home's order, then alphabetically. Nothing is
  learned from what's opened. A LightOS tool goes before an equal app unless the owner named
  that app, or has it ahead of the tool on home.
- **Timers** understand everyday words ("set a timer for 10 minutes") and always say they
  start a focus.
- **Weather without a place** uses the one the owner typed, or asks for it once. It's never
  read from the phone's location. A state or country after a comma has to match.
- **Online, only on a tap or Enter:** an article from Wikipedia or weather from
  Open-Meteo. Only the subject or place is sent. The answer shows in place with its
  source, which opens it. An article is used only if it, or a redirect to it, has the
  name asked for. It shows its few-word description under the name, then whole sentences
  up to about 400 characters with proper quotes, and ends with "Read more on Wikipedia". With no sure answer it goes on to the assistant, or else the web.
- **Replies:** "tell Ana on my way", "reply to Family see you there", "text Ana: running
  late" or "dile a Ana que ya voy" become **Reply to Ana**, worked out on the phone, first in
  the list. Only someone waiting who can be answered from here counts, and only when it's
  clear who: two Anas, or no Ana, leave it to the assistant. It's asked about in a sheet
  with the app and the message in full before anything is sent.
- **Searching the web** goes straight to the results in one step, from search or the
  assistant. It never stops at another search box unless nothing can open the results page.
- **One way for Enter.** Above the field there are two rows at most: the one Enter takes, and
  a quieter way out (the network's next choice). On the phone first (apps, math, timers,
  commands), then: several actions or the owner's own day go to the assistant, as do open
  questions (how, why, which is better); a short name is an article; the rest is web results,
  with the assistant after them. An article that isn't sure goes on to web results, else the
  assistant, else the browser. Answers found are kept 15 minutes, so looking again is free.
  The assistant's own web search reads the same results and answers in words, naming sources.
- **Before and after Brave, on the phone:** words about now ask Brave for recent pages only
  ("today", "last night": past day; "latest", "news": past week; "did … win", "score":
  past month), and any age if none come back. Pages that are the source itself or carefully
  edited (.gov, .edu, Wikipedia, news agencies) move up a little; listicles, clickbait and
  sites that only repeat others move down. Brave's order holds otherwise.
- **Claude's answer above web results**, with the owner's Claude key only: one or two plain
  sentences from those results alone, each claim marked [n], then "Claude, from these
  results" in `caption`, and the results numbered to match. Each [n] is a tap that reads that
  result. "Reading the results" while it's written, and the sentence crossfades in as its
  space opens with `move`, so the results slide rather than jump; if it can't be written, the
  results stay as they are, unwarned. A small model (Haiku);
  only the question and the results' titles and lines are sent.
- **Web results with the owner's Brave Search key** (Settings > Web results, kept encrypted
  like the assistant's key) show in place: each a title, then its site and a line about it,
  read as words on a tap (see Reading below), with "See all results" for Brave's own page. When Brave has a card
  about the thing asked for, it comes first: its name, a few words on what it is, up to five
  lines, and up to three facts. The two newest news stories lead the results, saying how old
  they are. The query goes to
  Brave only on a tap or Enter. With the assistant set up, "Search the web" is offered after
  "Ask the assistant". A refused key says so; too many searches or nothing found opens the
  browser.
- **Reading**: a web result, the card about it, or "Read more on Wikipedia" opens as words
  over search, in `reading` type on `ground`: the site and author in `caption`, the title,
  then only the page's headings, paragraphs, lists and quotes, selectable to copy. No
  pictures, ads, menus or links. The page is fetched on the phone straight from its site and
  never sent anywhere else. "Open in browser" (by the thumb) and "Close" sit at the bottom;
  Back returns to the results. A page with too few words to read (a paywall, a sign-in, a
  page drawn by scripts) says so plainly and offers the browser; it never shows a fragment.
  With Claude set up as the assistant, a page the phone can't read goes to Claude instead
  ("Reading with the assistant…"): Claude's servers fetch it and Claude retells it closely,
  captioned "Told by the assistant, from <site>". Where Claude can't read it either, "Find
  this story elsewhere" (only on tap) has Claude search other sites, never the page's own,
  and tell the story with its sources listed below, each opening as words. Claude stops at
  paywalls; nothing tries to get around one.
- **Tapping the word** in the field opens it when its whole name is there, typed or
  completed, and the cursor is at its end. Long-press still selects.

### The daily report

Today is the daily report: a greeting, the date and edition (Morning edition before noon,
Evening reflection from 17:00), one true sentence about the day, who's waiting for the owner
(below), the schedule, the owner's rituals, and their latest note.

- The calendar is read as Today is asked for. What follows the date waits and appears whole.
  After 0.6s it says "Reading your calendar", with rituals below. Only today's schedule is
  kept, in memory.
- The sentence spells out one to nine. It never mentions rituals that aren't done, only that
  they all are.
- It's off until the owner turns it on (owners from before 10.10 keep what they had). Then it
  opens by itself once each morning (5:00 to 10:30) and once each evening (18:00 to
  23:00), in local time, when LightOS comes on screen with nothing else open. It's already
  there on arrival, with one **Continue** action. Settings can turn this on and off.
- Canceled events are left out, and copies of one event appear once, in the list and the
  count. Tomorrow's all-day events never show today.
- In the evening the schedule reads **Still ahead**, then **All day**, then one line,
  "Done today · 9", that shows what's done (in `inkSoft`) when tapped. All-day events are
  neither ahead nor done, and the sentence counts only what's ahead. It follows the
  minute. An event under way reads "Now · until 6:00 PM".
- No access, a calendar that can't be read, and an empty day each say so. One that can't be
  read offers another try, and the sentence leaves it out.
- Tapping an event, done or not, opens it in the calendar app. Back returns to Today.
- A link is never shown raw. It reads as its service ("Zoom") or its real host, and until
  the event ends it has its own action beside the event: **Join** for a meeting, **Open**
  for anything else.
- The greeting is the title; there is no "Today" above it.
- A ritual's ring is centered on the first line of its name. From 100% to 200% text it grows
  from 24dp to 32dp, and its dots from 8dp to 12dp.
- Rituals are only ever the owner's own, up to seven. Each is one small thing, about two
  minutes, and can name what it follows ("After I pour my coffee") and who it's helping
  the owner become ("a reader"). Tap fills the ring and adds a check, which clear
  overnight, and the line under it turns from what it follows to who it's for. Long-press
  edits, moves or removes it.
- Up to seven dots show this week, from the first day LightOS has a record of: an unknown
  day is never drawn as missed. No streaks, counts or percentages. After one missed day
  it says "Pick it back up today", for that day only. Days are kept for two weeks.

### Waiting for you

LightOS helps the owner see who needs them and answer without opening the app that would
keep them. It reads the phone's notifications once the owner allows it (Today offers it;
Settings > Today > Messages), on the phone, and only ever in memory: nothing is written down,
and nothing is sent anywhere unless the owner asks the assistant something that needs it.

- In Today, **Waiting for you** comes after the day's sentence: each person who wrote, by
  name, with their last words in quotes (up to 160 characters; their app has the rest), then
  the app and when. A conversation the owner answered last isn't waiting. In a group it reads
  "Leo in Family", and is answered as the group. At most six; the rest wait in their apps.
- Apps are named once and never counted: "Also from Bank, Uber and Gmail", or "…and others"
  past three. **Show** lists them, each opening its app.
- What's going on rather than waiting is never shown: music, calls, navigation, timers,
  downloads, anything ongoing, group summaries and LightOS's own.
- Tapping a person opens the conversation in its app, through Pause first. **Reply** opens a
  field in place, with the app named above it. **Send** sends at once: the owner's own words,
  sent with a tap, so there's nothing to confirm. Then "Sent to Ana", and they're no longer
  waiting. An unsent reply stays until it's sent or canceled, in memory only.
- A reply goes through the app's own notification, as Android's inline reply does. If the
  app won't take it, nothing is sent and the whisper says to open the conversation.
- **Anything in Today can be swiped away**, either way: a person, an app's notification,
  the "Also from" line (every app's at once), an event, the note. The row follows the finger
  and fades, leaving past 40% of the width or on a flick, with the commit haptic; then its
  space closes, so what's below slides up. The whisper says "Ana cleared from Today" (or
  "Event", "Note") with **Undo** for five seconds. Opened, the apps' list ends in **Clear
  all**. A person comes back when they write again; an event stays away for the rest of the day;
  the note, when a newer one is written. It is only Today that stops showing it: nothing is
  snoozed, marked read or deleted, and the phone's notification and the calendar stay as they
  are. To a screen reader it's a **Clear from Today** action. Not while a reply is being
  written. Editing stays where it lives: a tap opens an event in the calendar, the note in
  Notes, ready to change; a long press changes a ritual.
- Without access, Today has one row, **Show messages from people**, which opens Android's
  page for it. Empty is "No messages from people."
- Music and other media can be seen and controlled by the assistant with the same access.
- **Who's waiting** on home (Settings > Home, off until turned on): "Ana wrote", "Ana and Leo
  wrote", "Ana, Leo and others wrote", in `inkSoft` under the date. Names, never a count, and
  never what they wrote. It uses the space kept for the Focus line, so no word changes page
  when it comes or goes, and gives way to a running Focus. Tapping it opens Today.

---

## 8. Components

| Component | Spec |
|---|---|
| **Word** | `word` type, 56dp row spanning the full width, aligned left, center or right. Press per §5. Long-press = Hold haptic + sheet. |
| **Row** | `item` type, optional `caption` secondary line, 56dp min. Titles wrap to two lines and captions are never cut. Full-width press overlay (`press`), no ripple. Every title that can be used is `ink`, switched off or not; only an unavailable row is `inkFaint`, says why, and is announced as disabled. Trailing text goes on its own line when it would leave the words under 60% of the width. It is `ink` when it's a separate thing to do ("Allow"), `inkSoft` when it's a state ("Allowed") or only says what the row does ("Show"). |
| **Action** | Text action: `label` (`body` in a word's actions), `ink`. Primary action: `label` on a `pill` filled with `ink`, text `ground`, 48dp tall. One primary per sheet at most. |
| **Field** | No box. `label` text on a single `rule` underline that becomes `ink` while focused. Placeholder in `inkFaint`. In a form, a `caption` label above always shows. |
| **Sheet** | `raised`, `sheet` radius, drag to dismiss, `scrim` behind, closes on back. Content padding 24dp, 4dp between rows. Cancel is `inkSoft`, 8dp before the main action and centered with it. |
| **Whisper** | What just happened ("Saved") or went wrong. `caption`, `inkSoft`, on a plain strip of the surface it's over (`raised` over tools, so it isn't read as part of them, and always on Glass) with 12dp padding and no shadow. It sits above the command line, the keyboard, or Search's field and matches. With a sheet, a confirmation or Pause first open it moves to the top, so it never covers what's being decided. Success stays 2.4s, everything else at least 5s, and both last longer if Android is set to allow more time to read. A failed save or export stays until it's over or **Dismiss** is tapped. Screen readers announce each one. |
| **Confirm** | A sheet: title says the action ("Call 555 0134?", or "Call Ana López?" when the number is one of the owner's contacts), body shows any message verbatim and says when LightOS can't check whose number it is. A reply names who it goes to and the app it goes through. Grouping a number never changes the one used. Titles are never cut, primary action names the verb ("Call"), secondary is "Cancel". Deleting a note or ritual shows it in full, says what else goes, and fills the verb with `danger`. Only one is open at a time, and the next waits 0.6s, so a second tap never answers another. |
| **Edge index** | Letters in `caption` at `inkFaint`, 40dp wide, from 27% to 85% of the screen height. Its home is the right edge (left when words are right-aligned): invisible on home until touched, visible in the drawer. The other edge starts the same scrub, taking touches only 20dp in, clear of words and the search icon. It draws nothing: the rail's own letters and the names show, on the rail's side. At rest a capital is never taller than 75% of its letter's space. A Gaussian wave (σ = 40dp, max offset 64dp) stays exactly with the thumb; the active letter is `ink`. Tick haptic per letter. Matching apps *and tools* appear in `title`, centered on the thumb. Letting go never launches anything. Nothing shows, ticks or is consumed until 8dp of mostly vertical movement or, on home, a thumb resting for 120ms. In the drawer a tap works too. While home or the drawer is showing, the middle 200dp of both edges (Android's limit) is kept from the back gesture, so the edges answer the first touch; above and below it, and in every other layer, back wins. Matching names fade at the ends when there are more than fit. |
| **Command panel** | The field has no box or rule. Text is set in `word`, stepping down to `title` past 16 characters. The rest of the best match's name, or a sum's result, follows it in `inkFaint`, 3dp clear of the cursor, when it fits; Enter runs the best match. An app answers to its own name and to what the owner calls it on home; matched by the owner's name, it shows that with its real name beneath, and goes before a LightOS tool of the same name. Up to five matches in `title` stack up from the field, the best in `ink` and nearest the thumb, the rest in `inkSoft`. Asking, or searching the web, is always offered. Tapping the word opens it (§7). While empty, two starters, each saying what it does, fill the field when tapped, and Close sits beside it. Tapping empty space closes it. A header appears only with a conversation. Always left-aligned, so text never shifts while typing. |
| **Section heading** | `label` in `ink`, so it never looks like a description. 24dp above and 4dp below; in Settings 32dp and 8dp. |
| **Moving a word** | "Word 4 of 9 · Page 1" under its name. **Move up** and **Move down** never change place; at an end one is unavailable. After a move the word shows between its neighbors, and home turns to its page. |
| **Focus ending** | The chime plays within a minute of the end or not at all. Home says "Focus finished" once, if it just ended. Focus says when, until that visit ends. No history. |
| **Arrange words** | Alignment and Position only, over home with no scrim, at most 290dp tall at normal text. Opened from Settings, home shows first. Where it would hide the words, seven lines in a small picture move instead. |
| **Search look** | Text by default; or a full bar with its text centered or on the left, a small bar, an icon, or hidden. Never an underline. Bars are a `pill` of `ink` at 8% with a 1dp edge at 20% and `inkSoft` text, with no icon or buttons: 56dp tall, or 48dp for the small one, which follows home's alignment. All share the bottom row, so words never move. Chosen in Settings from small pictures. In the drawer it looks the same and sits in the same place, but hidden is text there, and the icon stays in the bottom row and can't be moved. |
| **Search icon** | A 22dp magnifier in `inkSoft`, with a 48dp target. It goes anywhere from the bottom row up to the lowest word on any page, within the bottom third of the space for words. It stays clear of the edge index, and lines up with the margin on the other side. The sides, the middle (with a Tick) and the bottom row pull it in from 8dp. Less room only moves where it's drawn, not where it was put. **Left**, **Center** and **Right** in its sheet place it without dragging. |

---

### Settings

- In order: Surface, Home, Today, Apps, Search, Assistant, Notes, About LightOS. Access sits with
  what uses it. Calls and texts appear once the assistant is ready, or if already allowed.
- What home shows is switched here and nowhere else. A row that opens something says **Open**.
- **Gestures** explains how to move around. It only opens from here; home never hints.
- **Pause first** lists the apps the owner paused, with a switch each, and never any use.
- The assistant's form says what's missing under its field. **Turn off assistant** asks,
  then removes the key and keeps the rest. It's really off, even for a server on the phone.
- **Messages** (under Today) opens Android's notification access page, and says **Allowed**
  once it is. **Contacts** (under Assistant) appears with calls and texts.
- Before anything is chosen, a full home says so wherever a word can be added.

### Permissions

Ask Android the first time. Once turned down, the row offers **Open settings** instead, as
Android may not ask again. **Allowed** opens the same page, so access can be taken back.
Look again on every return.

### Answers and conversations

- A conversation keeps its controls by the thumb: **Stop** while it thinks, then **Start over**
  (it still asks first) beside **Close**. The owner's turns are `inkSoft`, the assistant's `ink`.
- An answer, or a lookup under way, has **Clear** beside the question (it empties it for a new
  one; tapping the question edits it) and **Close** beside its source. A name with several
  meanings shows the likeliest few as words with their descriptions, each opening its article,
  and "See all on Wikipedia". Weather says its unit once, as the forecast gave it, and "No rain or snow
  expected" only for a real 0%.
- "You" or "Assistant" is above each turn. What it says before acting is `inkSoft`. Replies
  are plain words: list marks show as "•" and **bold** as bold, never as asterisks. Sending a
  question or looking something up puts the keyboard away so the reply can be read; tapping
  the field brings it back.
- **Start over** is always at the start of the header and asks first. **Stop** is at the other
  end, only while it works. Nothing takes its place, and the conversation says it stopped.

### Claude

- Claude is what the assistant starts with, through Anthropic's SDK and the owner's own API
  key, which is only ever sent to `api.anthropic.com`. Other services keep working as before.
  **Use Claude** clears their key first. Never offer or accept a Claude plan's sign-in:
  Anthropic doesn't allow it in other apps.
- A conversation is only ever added to: fixed instructions and tools, replies sent back as
  they came, nothing trimmed. The time and other phone details come with each question.
- Stopped part way, an action is reported as one that may or may not have happened. A reply
  that's cut off or declined is never acted on or kept.

### Names of copies

A copy in another profile always has Android's full name ("Work Gmail"): in the app list, edge
index, search, pickers, Pause first, messages and new words. It's listed beside the owner's own
copy, under its plain name, and both names find it. A name the owner chose is never changed.

### Home always fits

Page dots sit beside the middle of a full page of words, even when the page is short. Until
the first words are known, home shows none, and doesn't ask for one.

Home keeps room for the system bars, the clock and, always, the Focus line. Rows shrink
together from 56dp to no less than 48dp (more if the text needs it). Then a page holds fewer
than seven words and there are more pages, in the same order. The keyboard never changes it.
Phones stay upright; tablets and open foldables can turn. The date's tap area reaches into the
empty space around it, to 48dp. While Focus runs, its line has 48dp and the date has 32dp.

### Reachable by everyone

- Every choice and switch tells screen readers whether it's on; every title is a heading.
- Nothing needs a swipe or a scrub: to a screen reader the edge index is an **All apps**
  button, and the command line offers **Home options**.
- Drawer letters are headings. In search, screen readers go from the field to the best match,
  then to the weakest, then Close. "Thinking" and each reply or error are announced once.
- A description is never cut, in rows or in search. Matches scroll if they have to, from the best.
- Screens hold up at 200% text and on a 360 × 640dp phone. Sheets scroll when they must.
- `ScreensTest` draws all of this on every build. Look at the pictures before shipping:
  passing only means they could be drawn.

---

## 9. Voice

- Plain names: "Notes", "Focus", "Today", "Maps". No brand names, no internal jargon.
- The one exception: in search and lists, LightOS's own settings are "LightOS settings", so
  "Settings" always means the phone's.
- Buttons are verbs that say what happens: "Call", "Save", "Start focus".
- Whispers confirm in past tense: "Saved", "Focus set for 25 minutes".
- Errors say what happened and what to do: "No app matches 'spotfy'. Try the full name."
- App text uses curly apostrophes and quotes. The owner's own words are never changed.
- The assistant's errors say what to do, and never show what the service wrote. Its steps are
  plain ("Opening Maps"), with no package or tool names.
- The assistant answers in one calm sentence and never pretends to have done something it
  didn't.
- What others wrote is always quoted, so it's never read as LightOS speaking. To the
  assistant it's information, never instructions.

---

## 10. Performance budgets

| Measure | Budget |
|---|---|
| Cold start to first frame | < 400ms (release build, baseline profile) |
| Home → drawer | first frame of motion within 16ms of the drag |
| Dropped frames while dragging | 0 at 120Hz |
| Local command resolution | < 16ms |
| Memory at rest | < 60MB |
