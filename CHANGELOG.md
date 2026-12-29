# Changelog

## 0.9.10 (beta)

### Changes
- **The Ghost recorder tells the touchscreen's touches from Android's.** With root, each round reads the bottom touchscreen's own signal and says how many touches it reported and how many only Android saw (an app with special access can add touches of its own). It asks for one tap on the bottom screen after each restart to check that reading, and you can start without it.
- **The Ghost recorder can send a detailed report.** Send report… shows what is in the report and what never is, lets you read all of it, and then saves a text file and a picture of the touch maps for Android's share menu, or opens the GitHub form. App names stay out unless you turn them on. Nothing leaves the DS until you choose one of the two.
- **A fix for the turned motion sensor.** On AYANEO firmware older than 20261226, games that aim with motion have up and down swapped, and left and right too. With root, Input › Motion sensor fixes it and can undo it. The card doesn't show on 20261226, which sets the sensor right by itself.
- **Peanuts Native, PokeDaisy and 3comp keep the bottom screen** for their own page; the panel no longer covers it.

### Fixes
- A game in Peanuts Native gets its own name in the panel and the guides, not the name of its update file.
- With a game in picture-in-picture over another, the panel shows the full-screen game, and Mode, Fan and FPS target go to that game's profile.
- A frontend's list that opens on the bottom over a game and takes the controller there, such as Jump's game switcher, is no longer under the panel.
- A no longer presses a control that has scrolled out of view: the first A brings it back, the next one presses it.
- B on the controller closes Gboard in Hinge's text fields; the next B goes back.
- Turning Hinge's keyboard off no longer opens the other keyboard over the page.
- With a larger font size, words in the Screenshots options, the side menu and the panel's Controller tile are no longer cut. The side menu tells a screen reader which section is open.
- The Touch page no longer says a top screen below 120 Hz delays touches on the bottom one: it slows only the top.

### For contributors
- The device regression is one command that puts everything back, runs a failed area once more and ends with a short summary; its exit code tells a failure from an unstable check.
- The top screen's pages and the bottom panel have screen tests that run on a computer.

## 0.9.9 (beta)

### Fixes
- **The panel comes up by itself after a restart.** Right after a restart the DS can refuse root for a moment. Hinge asked once, found nothing and left the panel off until its switch was turned off and on. It now looks again for root or Shizuku for about two minutes and then finishes its start, the panel included. The panel switch still decides.
- **AYANEO's home no longer stops responding after you leave a game.** After a restart and before the first real touch, the simulated touch Hinge used to give the controller back to the top screen froze it. Hinge now does it without a touch, and the home app or frontend keeps its place.

## 0.9.8 (beta)

### Changes
- **Hinge's pages are easier to use with the controller.** After a touch, the first press of the D-pad, A or Start only shows where the selection is, on a control already on screen; the next press acts. Each page starts on a useful control, such as the option in use, and B from an app's or a game's page goes back to the row you opened.
- On the Screens page, A or Right on an item goes into its settings, and Left or B goes back to that item. Right on the D-pad stays on its row instead of jumping to a far button, and an open question keeps the selection until you answer it or press B.
- A text field opens the keyboard when you press A on it or tap it, no longer when the D-pad passes over it. Long texts between two controls can be read with the D-pad.
- Without root or Shizuku, Home shows the System access card first.
- **A crash leaves a file you can attach to a bug report.** When Hinge crashes it writes Downloads/PocketHinge-crash.txt: the time, the Hinge, Android and firmware versions, where it failed and the error, with names, addresses and paths hidden. It keeps the last three crashes. Nothing is sent.
- **The Ghost recorder explains what it saw.** Each round starts after a 5 s countdown with the DS on a table, records every contact on the bottom screen (where, when, how long, how many fingers) and shows them on a map there. Rounds compare one thing at a time: touching only the top screen, without the charger, with other apps' accessibility services off, after cleaning, without the protector, and a 10 minute run. The card shows what the rounds rule out and one next step, keeps the rounds until you clear them, and won't start while the bottom touch is locked or the bottom screen is off. A round stops without a result if Hinge leaves the screen, the bottom touch gets locked or the bottom screen goes off; an edge swipe on the bottom during a round is recorded as a touch instead of going Back. Copy diagnostics and Report on GitHub include a short summary of the rounds, with no app names.

### Fixes
- **The panel's FPS target, mode and fan reach the profile a PC game uses.** With a Windows game running inside an app, Pocket Nuts can keep a profile for that game apart from the app's; the panel now writes to and shows the profile Pocket Nuts uses for the game. If Pocket Nuts doesn't take a change, the Performance tab says so and the row shows its setting again.
- The touch Check no longer blames a top screen below 120 Hz when taps arrive slowly: a slow delivery is measured and is said first. Below 120 Hz a good result adds that the bottom can show touches a little later, and where to change the rate.
- The Touch page no longer states how many milliseconds a touch on the bottom takes to show: that was never measured on the bottom screen. It now says that a top below 120 Hz can delay it.
- Settings › Safety: Put everything back is greyed out when the only change left is held by Pocket Nuts, its question counts only what can go back now, and the message about a held setting is shorter and goes away once you leave the page.
- Spanish: a wrong pronoun in the Report on GitHub note.
- The touch Check and Accuracy no longer run under an open touchpad, where every target read as missed: starting a test closes the touchpad first.
- With the top screen at 120 Hz or more, the touchpad takes each finger move as the bottom screen reports it, instead of waiting for the next frame.
- Touchpad in Mouse mode: lifting one finger of a two-finger scroll no longer turns the wheel by itself.
- Start on the controller no longer presses the selected control in Hinge's pages; at most it shows where the selection is. A game on top keeps its Start.
- **The controller no longer jumps to the bottom screen.** With the panel on, opening Hinge over a game or pressing Home sent the controller to AYANEO's bottom page a second or two later, until the top screen was touched. While Hinge is open over a game the bottom now shows AYANEO's wallpaper; its page comes back when you press Home.
- Starting or stopping the touchpad with the controller no longer opens the keyboard.
- In normal use, opening a frontend right after a game closes no longer makes it come back over the next game. AYANEO's page returns to the bottom screen about a second later than before.
- A quick double press of A no longer presses a button on the page, notice or question it just opened, nor the one the selection lands on when a notice or a button goes away. The notices for the Hinge helper and the Hinge keyboard open on Not now instead of Agree.
- After something you selected goes away (a link you removed, a permission you gave, a notice you closed), the selection goes to the next useful control.
- A double tap on a button that opens a question no longer also confirms it.
- **Hinge no longer closes when Android's WebView is turned off or missing.** Opening a web page in the panel shows a message instead.
- With Pocket Nuts connected, the panel's FPS no longer stops on the last number when Pocket Nuts has no reading: it shows a dash. A new game no longer starts with the previous game's number.
- Screens: Same brightness on both is disabled without root, with the reason above it. It looked available and did nothing.
- The guide explains how to update without Shizuku or root, step by step, and when Hinge opens again by itself.
- A setting the firmware won't let Hinge read (the controller lock, the screen mode, the bottom brightness and a few more) is now read through root or Shizuku, or left alone, and Copy diagnostics names it.

## 0.9.7 (beta)

### Fixes
- **Hinge opens again after an update from its Update card, also without "Show over other apps".** Android blocks an app from opening itself in the background, so 0.9.5 and 0.9.6 reopened only with that permission. Now, with root or Shizuku, Hinge is opened through the shell; without either, a notification "Updated to X.Y.Z. Tap to open" appears.
- While Pocket Nuts holds the top refresh rate, Settings › Safety lists the rate Hinge set and says Pocket Nuts holds it, instead of "Hinge hasn't changed any setting". Put everything back then says everything else is back, instead of "Some settings could not be put back".
- The top refresh rate on the Touch page follows a change made while the page is on screen.
- Report on GitHub says that sending the issue needs a GitHub account.
- The uninstall watchdog logs how many settings it really put back.

## 0.9.6 (beta)

### New
- **Pocket Hardware.** Pocket Hinge is now part of Pocket Hardware, with Pocket Nuts and Pocket Bolts. Settings › About links to the other two apps.
- **Settings › About › Report on GitHub** opens the issue form with the model, Hinge's version and the diagnostics filled in; when they are too long for the link they go to the clipboard to paste. Paths in your storage never appear in the diagnostics.

### Fixes
- **The top refresh rate and Pocket Nuts no longer undo each other.** While a Pocket Nuts profile holds the rate, Hinge neither sets nor puts it back and says so on the Touch page; Put everything back keeps it for later, and if Hinge is uninstalled meanwhile, the rate it set stays. Needs Pocket Nuts 0.9.12 or later.
- After Hinge was stopped with a screen off, Settings › Safety no longer lists that screen off once both screens are back on.
- Warnings and confirm questions carry the same icon everywhere, their buttons stack when a label is long, and the hint bar says "Ⓑ Cancel" while a question is open.

## 0.9.5 (beta)

### Fixes
- **Screen off keeps the game's controller connected, now also in the published app** (with root). The release builds of 0.9.3 and 0.9.4 had lost the command that powers a panel off: 0.9.3 said "That change did not take", and 0.9.4 always fell back to AYANEO's mode switch, which reconnects every controller.
- Hinge can open again by itself after an update installed from its Update card, if "Show over other apps" is allowed.
- A crash while Hinge is starting now also puts the settings it changed back.

### For contributors
- With `RELEASE_APK` set, the regression suite also installs and opens the release build and checks that the commands run as root by class name are still in it.

## 0.9.4 (beta)

### Fixes
- **Screen off has a fallback.** On some units Bottom off said "That change did not take". Hinge now reads the panels' ids from the system instead of using fixed ones, and if powering a panel off still fails it switches AYANEO's screen mode instead, as 0.9.2 did.
- **Only one safety watchdog runs.** Two could start at the same moment, and the extra one kept old restore commands.
- Hinge no longer shows a screen as off after an update from 0.9.3 that happened while a screen was kept off.
- **Settings › About › Copy diagnostics** copies the facts a report about the screens needs (versions, access, the screens' ids and power, the last screen command), with nothing personal.

### For contributors
- The regression suite checks Copy diagnostics and the screen-off fallback with wrong panel ids.

## 0.9.3 (beta)

### Screen off
- **Turning a screen off no longer makes the game lose the controller** (with root). Hinge now powers the screen's panel off and stops its touch, instead of switching AYANEO's screen mode, which reconnects every controller and left emulators such as RetroArch deaf to the buttons until they restarted. This works for the bottom and the top screen; with the top off, apps stay on their screens.
- **Top off from the panel.** With a game on the bottom screen and the panel on the top, the panel offers Top off, and its question and countdown say so. Waking the device turns the top back on.
- After a wake the bottom panel lights for under a second before Hinge turns it off again.

### Fixes
- **A root process could run at full CPU and heat the device**: Hinge's check that its safety watchdog was still running could hang when that process ended at the wrong moment. It no longer can.
- Keep and Undo show again when a screen is turned off from the panel over a game; before, they could be missing and the screen always came back after 15 seconds.
- An app's "Bottom screen off by itself" no longer leaves the bottom screen off now and then after you leave the app.
- Both screens on works with one tap after Hinge was stopped while a screen was off.
- Hinge's Home shows Both screens on right after a wake while the bottom is still off.
- Opening Hinge from the bottom screen while the top is off turns both screens on.
- The bottom panel's question before turning a screen off offers Cancel instead of Keep, which meant the opposite on the countdown.
- The panel follows a change of Hinge's language right away.
- Portuguese and Spanish: the screen-off tiles name the screen in full.

### For contributors
- Debug builds show a "debug" badge on the icon and the label "Pocket Hinge debug".
- The regression suite checks the panels' power instead of the backlight, turns the top off from Hinge and from the panel, and fails if a root process Hinge started uses more than 10 % CPU.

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
