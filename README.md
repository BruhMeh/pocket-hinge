# Pocket Hinge

Pocket Hinge makes the **AYANEO Pocket DS**'s two screens and its controls work as one device, then adds tools for
the bottom screen while you play. It runs only on the Pocket DS.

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

The full guide: [docs/GUIDE.md](docs/GUIDE.md).

## Requirements

- AYANEO Pocket DS. On any other device Hinge says that most features will not work there.
- Optional: [Shizuku](https://shizuku.rikka.app/) or root (AYANEO's own root daemon, or Magisk) for the features that
  change system settings.
- Optional: [Pocket Nuts](https://github.com/BruhMeh/pocket-nuts) for FPS, AutoTDP and fan controls in the bottom
  panel.

## Access

Hinge asks for each kind of access once, during setup, and says what it unlocks. A control that needs access you
haven't given is greyed out, with the reason next to it.

| Access | What you get |
|---|---|
| None | The guides, notes and checklists, the touch tests, the bottom panel's numbers and links (with Display over other apps), the keyboard and the touchpad's Touch mode (with the Hinge helper) |
| Shizuku | Most features: controller lock, screen modes, top brightness, screenshots, moving and swapping apps, touch fixes, the touchpad's Mouse mode |
| Root | Everything, adding bottom brightness, the full bottom touch lock and dimming the bottom screen while the panel is quiet |

The Hinge helper is an accessibility service. It tells Hinge which app is in front on each screen and, with the
touchpad on, taps and scrolls on the top screen where you point. It reads no text or screen content.

## Install

1. Download the latest `PocketHinge-<version>.apk` from [Releases](https://github.com/BruhMeh/pocket-hinge/releases).
2. Open it on the Pocket DS and allow installing from that source when Android asks.
3. Open Hinge and follow the setup. It can download and install Shizuku for you if you want it.

Hinge checks GitHub for new versions and offers to update itself.

## Privacy

Nothing leaves the device. Hinge has no account, no analytics and no ads.

- The network is used only to check GitHub for Hinge updates, to download Shizuku when you ask for it, and for the
  guide pages you open in the bottom panel.
- **The Hinge keyboard keeps nothing you type, passwords included:** no history, no suggestions, nothing sent anywhere.
- Saved guides stay in Hinge's private storage, for your own reading. They are left out of backups and device
  transfers and never shared. Saving a page happens only when you tap Save guide.

## Licence

Pocket Hinge is free software under the GNU General Public License v3.0: see [LICENSE](LICENSE). Third-party work
included in the app is listed in [NOTICE](NOTICE).

Pocket Hinge is not affiliated with AYANEO. Game guides belong to their authors and sites.
