# Changelog

## Unreleased

### Fixes
- **Screen off no longer makes the game lose the controller** with root: Hinge powers the screen's panel off and stops its touch, without switching AYANEO's screen mode, which reconnects every controller. This covers the bottom and the top; with the top off, apps stay on their screens, and waking the device turns the top back on.
- **The bottom panel on the top screen** (a game on the bottom) offers Top off, with Keep and Undo on the bottom screen.
- Keep and Undo show on the top screen again when the bottom is turned off from the bottom panel; before, they could be missing and the bottom always came back after 15 seconds.
- An app's "Bottom screen off by itself" no longer leaves the bottom screen off now and then after you leave the app.
- Both screens on works with one tap when AYANEO's panel turned the bottom off after Hinge had stopped.
- The bottom panel's question before turning the bottom off now offers Cancel instead of Keep, which meant the opposite on the countdown.

## 0.9.2 (beta)

### Bottom panel
- **The panel takes the screen the game leaves free.** With a game on the top screen it shows on the bottom; with a game opened on the bottom screen it shows on the top, with the same tiles, tabs and guide reader.
- **By default, the panel covers whatever is on the other screen** while a game runs: AYANEO's page, a frontend's second screen or any other app.
- **Frontends** keep their second screen while you browse them and give it to the panel once they launch a game. RetroHRAI, Jump, ZNeko, ES-DE, Cocoon and iisu are found by themselves, because they declare themselves home screens.
- **Dual-screen emulators** (melonDS family, Azahar and other Citra forks, Lime3DS, Cemu, SeedlessDS) always keep both screens.
- **Apps › Can use the other screen** gives any app both screens. It replaces 0.9.1's "Bottom panel over this app"; an app you had set off there now keeps the other screen.
- **Dim the panel's screen while quiet** dims whichever screen the panel is on.

### Fixes
- Settings › Extras shows the Hinge helper as off right after Put everything back, so it can be turned on again.
- Home no longer says "Package installer" when Hinge was opened from the installer.
- The panel no longer shows while Hinge itself is on top.
- Apps no longer lists apps that were uninstalled.

### For contributors
- `tools/qa/regression.sh` runs a device regression on a Pocket DS over adb, covering install, first run, the panel rules, the controller lock, Bottom off, Safety, the uninstall watchdog, the keyboard, the touchpad, the guide reader, the Portuguese and Spanish layouts, dual-screen emulators and frontends. See the README.

## 0.9.1 (beta)

### Fixes
- Guide reader: Find no longer crashes when you type or delete quickly; the ⌄ key hides only the keys, so Find and its matches stay.
- Bottom panel: a game opened from a dual-screen frontend (RetroHRAI, Cocoon, iisu, ES-DE) now gets the panel, even while the frontend's own screen stays on the bottom. It comes back when the game closes.
- Apps: a new "Bottom panel over this app" switch lets the panel cover any app you choose on the bottom screen.
- Guides lists only apps that declare themselves games under Android games, so tools such as Pocket Nuts no longer show there.
- Home and the panel name the app on each screen correctly, for example Settings.
- Settings › Refresh notices when root access goes away.
- Safety: a top-brightness change that another app has already put back is no longer restored a second time.

## 0.9.0 (beta)

The first public version, for the AYANEO Pocket DS.

### Screens and controls
- Controller lock: Top, Bottom or Follow touch, the same setting as AYANEO's Controller Focus Lock.
- Both screens at a glance on Home: what each screen shows, Swap screens, Close bottom app, Bottom off.
- Opens on: each app opens on the screen you pick; apps that can't move while running reopen there.
- One screen off, with Undo for 15 seconds, Both screens on in Hinge and its notification, and both screens back if
  Hinge stops.
- Brightness for each screen or the same on both, and a light tint over the bottom screen.
- Screenshots of the top, the bottom or both, as one picture or two files.
- While an app is in front: controller, top brightness and bottom screen off, set per app and put back when it
  leaves.

### Bottom panel
- Quiet numbers while you play (FPS, Pocket Nuts' AutoTDP, power, temperature, battery), woken by a touch.
- Tiles for screenshot, swap, controller, screens, touchpad and keyboard; More opens Pocket Nuts or Pocket Bolts.
- Performance: Pocket Nuts' FPS target, mode, fan and overlay for the game on top.
- The Pocket Nuts parts (AutoTDP state, Performance) need Pocket Nuts 0.9.8 or later.
- Guide: the game's guides, note, checklist and files, edited with the panel's own keys.

### Guides
- Apps and Guides sections: each app's screen settings, and each game's guides, note, checklist and files, the game
  playing now first.
- Games inside emulators found from ES-DE, Cocoon and RetroArch.
- Save guide: a GameFAQs text guide exactly as written, a written guide's text with its source, a guide split into
  pages page by page, and maps and charts as pictures.
- Reader on the bottom screen: text sizes, Find, Sections from the guide's headings, the place kept. Map viewer with
  drag, pinch and Fit.

### Input
- Bottom keyboard for the app on top, in English, Portuguese and Spanish, keeping nothing you type.
- Touchpad on the bottom screen, in two modes: Mouse (a virtual mouse, with right click and scrolling; needs Shizuku
  or root) and Touch (Hinge's pointer, a tap is a touch on the top screen). Switch on the pad while it runs.

### Touch
- Latency, accuracy and ghost-touch tests for the bottom screen.
- Bottom touch lock, and two lasting fixes: top refresh rate and the edge-Back strip.

### Safety and more
- A ledger of every setting Hinge changes, Put everything back, restore after a crash, and a root watchdog that
  restores after an uninstall.
- Automation for Tasker and Key Mapper: a token-guarded broadcast for screens, controller, brightness, touch lock,
  swap, panel and screenshots.
- English, Portuguese (Brazil) and Spanish, following Android's app language on both screens.
- Self-update from GitHub releases.
