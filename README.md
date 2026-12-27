<p align="center">
  <a href="https://github.com/BruhMeh/pocket-hinge/releases/latest"><img src="https://img.shields.io/github/v/release/BruhMeh/pocket-hinge?color=3CCBE8" alt="Latest release"></a>
  <a href="https://github.com/BruhMeh/pocket-hinge/releases"><img src="https://img.shields.io/github/downloads/BruhMeh/pocket-hinge/total?color=3CCBE8" alt="Downloads"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/BruhMeh/pocket-hinge" alt="License: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/Android-13%2B-3DDC84?logo=android&amp;logoColor=white" alt="Android 13 or newer">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/BruhMeh/pocket-hinge"><img src="https://img.shields.io/badge/Obtainium-add_app-6E4FBF?logo=obtainium&amp;logoColor=white" alt="Add to Obtainium"></a>
  <a href="https://www.buymeacoffee.com/Brumeh"><img src="https://img.shields.io/badge/Buy_me_a_coffee-FFDD00?logo=buymeacoffee&amp;logoColor=black" alt="Buy Me A Coffee"></a>
</p>

<p align="center"><img src="docs/icon-512.png" width="128" alt="Pocket Hinge icon"></p>

<h1 align="center">Pocket Hinge</h1>

<p align="center"><i>Totally unhinged.</i></p>

Pocket Hinge makes the **AYANEO Pocket DS**'s two screens and its controls work as one device, then adds tools for
the bottom screen while you play. It runs only on the Pocket DS.

<p align="center"><img src="docs/media/both-screens-panel.png" width="480" alt="Pocket DS with Raposa do Sol on the top screen and Hinge's bottom panel on the bottom one: 62 FPS with a target of 60, Pocket Nuts' AutoTDP holding, charging, 39 °C, battery 19 %, and tiles for Screenshot, Swap, Controller (Top), Screens, Touchpad and More"></p>
<p align="center"><sub>Game in the screenshots: Raposa do Sol by tibonev (MIT licence).</sub></p>

- **Controller on the right screen:** keep the pad on the top game when you touch the bottom, or let it follow your
  touch.
- **Apps on the right screen:** pick the screen each app opens on, swap the two screens, close the bottom app, turn one
  screen off with a way back always shown.
- **Bottom panel:** while a game runs on top, the bottom screen shows FPS, temperature and battery, with tiles for a
  screenshot of both screens, swap, controller, brightness, touchpad and keyboard.
- **Guides and notes per game:** links, a note, a checklist and your own files for each game; save a GameFAQs guide or
  map and read it on the bottom screen, offline, while you play.
- **Bottom keyboard and touchpad:** type into the top app with keys on the bottom screen; use the bottom screen as a
  mouse (games with their own cursor get real mouse movement) or as a pointer that taps the top screen.
- **Touch tools:** latency, accuracy and ghost-touch tests for the bottom screen, a touch lock, two lasting touch
  fixes.
- **Safety:** Hinge remembers every system setting it changes and can put them all back, also after a crash or an
  uninstall (with root).

<p align="center"><img src="docs/screenshots/home.png" width="100%" alt="Hinge's Home on the top screen: what each screen shows, Screenshot, Swap screens, Bottom off and Close bottom app, and the device card, AYANEO Pocket DS, Root, all features"></p>

Bottom off, with the way back always shown:

<p align="center"><img src="docs/media/bottom-off.gif" width="640" alt="Bottom off from the bottom panel: Hinge first lists the ways back, the bottom screen turns off, the top screen counts down “back on in 15 s unless you keep it” with Keep and Undo, and Undo brings the bottom screen back"></p>

Type into the top app with keys on the bottom screen:

<p align="center"><img src="docs/media/keyboard.gif" width="640" alt="Android Settings search on the top screen and Hinge's keys on the bottom one: typing “font size” on the bottom screen fills the top search field, and the result appears"></p>

The bottom screen as a mouse for the top one:

<p align="center"><img src="docs/media/touchpad.gif" width="640" alt="The bottom screen as a touchpad in Mouse mode: a finger on the bottom moves the pointer on the top screen over Hinge's Guides list, a tap clicks Raposa do Sol, then its “Screen settings · RetroArch” link opens RetroArch's page"></p>

A saved guide on the bottom screen, with Find:

<p align="center"><img src="docs/media/guide-find.gif" width="640" alt="The panel's Guide tab for Raposa do Sol: a saved text guide, a note and a checklist. The guide opens where reading stopped, Find searches “boost” with the panel's keys, and Next steps through 5 matches"></p>

The full guide: [docs/GUIDE.md](docs/GUIDE.md).

## Requirements

- AYANEO Pocket DS. On any other device Hinge says that most features will not work there.
- Optional: [Shizuku](https://shizuku.rikka.app/) or root (AYANEO's own root daemon, or Magisk) for the features that
  change system settings.
- Optional: [Pocket Nuts](https://github.com/BruhMeh/pocket-nuts) 0.9.8 or later for FPS, AutoTDP and fan controls in the
  bottom panel; 0.9.12 or later so that both apps agree on the top refresh rate.

<p align="center"><img src="docs/media/both-screens-performance.png" width="480" alt="Pocket DS with Pocket Nuts' full overlay over Raposa do Sol on top, and the panel's Performance tab on the bottom: FPS target 60, Balanced mode, AYANEO fan, Nuts overlay Full"></p>

## Access

Hinge asks for each kind of access once, during setup, and says what it unlocks. A control that needs access you
haven't given is greyed out, with the reason next to it.

| Access | What you get |
|---|---|
| None | The guides, notes and checklists, the touch tests, the bottom panel's numbers and links (with Display over other apps), the keyboard and the touchpad's Touch mode (with the Hinge helper) |
| Shizuku | Most features: controller lock, screen modes, top brightness, screenshots, moving and swapping apps, touch fixes, the touchpad's Mouse mode |
| Root | Everything, adding bottom brightness, the full bottom touch lock, dimming the panel's screen while the panel is quiet, and screen off that keeps the game's controller connected |

The Hinge helper is an accessibility service. It tells Hinge which app is in front on each screen and, with the
touchpad on, taps and scrolls on the top screen where you point. It reads no text or screen content.

## Install

1. Download the latest `PocketHinge-<version>.apk` from [Releases](https://github.com/BruhMeh/pocket-hinge/releases).
2. Open it on the Pocket DS and allow installing from that source when Android asks.
3. Open Hinge and follow the setup. It can download and install Shizuku for you if you want it.

Hinge checks GitHub for new versions and offers to update itself.

To get updates through [Obtainium](https://github.com/ImranR98/Obtainium) instead: with Obtainium installed, open
[this link on the Pocket DS](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/BruhMeh/pocket-hinge)
and confirm. You can also add `https://github.com/BruhMeh/pocket-hinge` by hand.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/BruhMeh/pocket-hinge"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="48"></a>

## Privacy

Nothing leaves the device. Hinge has no account, no analytics and no ads.

- The network is used only to check GitHub for Hinge updates, to download Shizuku when you ask for it, and for the
  guide pages you open in the bottom panel.
- **The Hinge keyboard keeps nothing you type, passwords included:** no history, no suggestions, nothing sent anywhere.
- Saved guides stay in Hinge's private storage, for your own reading. They are left out of backups and device
  transfers and never shared. Saving a page happens only when you tap Save guide.

## Device regression

For contributors: `tools/qa/regression.sh <adb-serial> [apk]` drives Hinge on a Pocket DS over adb and checks
install and launch, the bottom panel's rules, the controller lock, Bottom off, Safety, the bottom keyboard, the
touchpad, the guide reader, the Portuguese and Spanish layouts, and the log for crashes. It is one command: it
prepares the device, runs, puts everything back and ends by itself, also when an area fails or the run is stopped. A
failed area runs once more by itself; a check that passes only then counts as unstable. The run ends with a summary of
at most 20 lines (also `qa-out/summary.txt`), and the exit code tells the results apart: 0 all passed, 1 a check failed,
2 could not start, 3 unstable only, 4 stopped. It stops at once if the screen ignores injected taps (after a restart,
touch the screen once first). It changes settings only through Hinge and reports any value it did not leave as it found
it. `--fresh` also checks the first run, `--watchdog` the uninstall watchdog. The dual-screen emulator check needs your
own games: set `NDS_ROM` and `N3DS_ROM` to their paths on the SD card (and `SD_CARD` if the device has more than one
card). `tools/qa/selftest.sh` checks the summary and the exit codes on a computer, with no device. Run the regression on
the release candidate before every release.

## Licence

Pocket Hinge is free software under the GNU General Public License v3.0: see [LICENSE](LICENSE). Third-party work
included in the app is listed in [NOTICE](NOTICE).

Unofficial community tool. Not affiliated with or endorsed by AYANEO or Konkr. Game guides belong to their authors and
sites.

## Like my work?

Pocket Hinge is free and made in my spare time. If it made your Pocket DS better, you can buy me a coffee: it keeps
new features coming.

<p align="center">
  <a href="https://www.buymeacoffee.com/Brumeh" target="_blank"><img src="https://cdn.buymeacoffee.com/buttons/v2/default-violet.png" alt="Buy Me A Coffee" height="60" width="217"></a>
</p>

## Pocket Hardware

<p align="center"><img src="docs/pocket-hardware.svg" alt="Part of Pocket Hardware"></p>

Pocket Hinge is part of Pocket Hardware, free and open-source apps for AYANEO and Konkr handhelds:

- [Pocket Nuts](https://github.com/BruhMeh/pocket-nuts): debloat and tune your handheld
- [Pocket Bolts](https://github.com/BruhMeh/pocket-bolts): emulators, set up for you
