# Pocket Hinge guide

Pocket Hinge makes the AYANEO Pocket DS's two screens and its controls work as one device. It runs only on the
Pocket DS.

## Access

Some features need more access than a normal app has. Hinge asks for it once, during setup, and tells you what
each part unlocks. Everything else keeps working without it.

| Access | What it unlocks |
|---|---|
| Shell (AYANEO's root daemon, or Shizuku) | Controller lock, screen modes, top brightness, screenshots, moving apps between screens, touch fixes, the bottom panel |
| Root (AYANEO's root daemon or Magisk) | Bottom brightness, the full bottom touch lock, dimming the panel's screen while the panel is quiet |
| Hinge helper (Accessibility) | Opening each game on the screen you chose, the touchpad, keeping the bottom panel above AYANEO's launcher pages |
| Shell for the touchpad's Mouse mode | A virtual mouse that games with their own cursor can use (Shizuku or root) |
| Display over other apps | The bottom panel (when the helper is off), keyboard keys, bottom tint, touch lock without root |
| Hinge keyboard | Typing on the bottom screen into the app on top |

A control that needs access you haven't given is greyed out, with the reason next to it.

If you take Hinge's permission away in Shizuku's app list, Shizuku stops Hinge, and Android then turns the Hinge
helper off and switches the keyboard back to your previous one. Turn them on again in Hinge when you give the
permission back.

## Sections

- **Home:** what each screen shows; Screenshot, Swap screens, Bottom off… and Close bottom app; the controller lock;
  Pocket Nuts' state; the bottom panel switch.
- **Input:** which screen the controller drives (Top, Bottom or Follow touch); the bottom keyboard; the touchpad; the
  motion sensor fix.
- **Screens:** brightness for each screen or the same on both; a light tint over the bottom screen; one screen off;
  what a screenshot captures and how it is saved.
- **Apps:** the apps you played, the one on top first. Each app's page: Open app, the screen it opens on, and what
  Hinge sets while it is in front (controller, top brightness, bottom screen off), and whether it can use the bottom
  screen. An emulator's page lists the games played in it.
- **Guides:** one row per game, the game playing now first, then games in emulators and Android games. Each game's
  page holds its saved guides, guide links, a note, a checklist and your own files, and links to its app's screen
  settings.
- **Touch:** tests for the bottom touch screen (latency, accuracy, ghost touches), the bottom touch lock, and two
  lasting fixes (top refresh rate, the edge-Back strip). The Ghost recorder runs in rounds of 60 s (or 10 minutes)
  with the DS on a table: the bottom screen shows where each touch lands, and the card compares rounds (touching only
  the top screen, without the charger, with other apps' accessibility services off, after cleaning, without the
  protector), says what they rule out and gives one next step. With root, each round also says whether the
  touchscreen itself reported the touches or only Android saw them (an app with special access can add touches of its
  own); one tap on the bottom screen checks that reading after each restart. Rounds are kept until you clear them.
  Once a round saw a touch, Send report… shows what the detailed report holds and what it never does, and lets you
  read it whole first. Nothing leaves the DS until you choose Share file (both files go to Downloads, then Android's
  share menu) or Open GitHub form, which opens a public issue: anyone can read what you post there. While a Pocket Nuts profile holds the refresh rate, Hinge
  leaves it alone and says so; Put everything back keeps it for later.
- **Panel:** the bottom panel's settings.
- **Settings:** access, Safety, extras, automation, updates, and Report on GitHub and Copy diagnostics in About.

<p align="center">
  <img src="screenshots/apps.png" width="49%" alt="Apps: RetroArch on top now, playing Raposa do Sol, then Pocket Bolts and Pocket Nuts">
  <img src="screenshots/guides.png" width="49%" alt="Guides: Raposa do Sol playing now, with 1 guide, 1 note and 1 of 3 done">
</p>

Hinge's pages always open on the top screen, so the game keeps playing when another app opens Hinge from the bottom.
Hinge follows the language you pick for it in Android's app languages (English, Portuguese or Spanish), on both
screens.

## Volume keys

With AYANEO's dual-screen volume on (its Dual Screen settings), the volume keys change the volume of the screen
you touched last, whatever the controller lock says. Touching AYANEO's bottom page or an app on the bottom sends
them to the bottom; touches on Hinge's bottom panel do not, so while the panel covers the bottom they stay on the
game on top. Bringing the game to the front again brings them back to the top.

## Screen off

You can turn one screen off from Screens, Home or the bottom panel. Before anything turns off, Hinge tells you every
way back:

<p align="center"><img src="media/bottom-off.gif" width="640" alt="Bottom off from the bottom panel: Hinge first lists the ways back, the bottom screen turns off, the top screen counts down “back on in 15 s unless you keep it” with Keep and Undo, and Undo brings the bottom screen back"></p>

- **Undo** for 15 seconds. Unless you choose Keep, both screens come back on by themselves. When Hinge's own page is
  not on the screen that stays on (the bottom off from the bottom panel, or the top off), Keep and Undo appear at the
  foot of the screen that stays on.
- **Both screens on** in Hinge, on the screen that stays on, and in Hinge's notification. With the top off, open Hinge
  from the bottom screen, which brings both screens back, or press the power button twice: waking the device turns
  the top back on.
- If Hinge stops, both screens come back on: within 5 seconds with root, otherwise the next time Hinge starts.

With root, Hinge powers the screen's panel off and stops its touch, and leaves AYANEO's screen mode alone. Every switch
of that mode makes Android reconnect all controllers, and a game that is running, such as RetroArch, can stop reacting
to the buttons until it restarts. Apps keep their screens: nothing moves from the screen that is off. After the device
wakes, the bottom panel may light up for a moment before Hinge turns it off again. Without root, or if powering the
panel off does not work on your unit, Hinge switches the mode, as AYANEO's own panel does; then the top's apps move to
the bottom while the top is off.

If something does not work, Settings › About › **Report on GitHub** opens the issue form with your model, Hinge's
version and the diagnostics filled in (versions, access, the screens' ids and power, the last screen commands). When
they are too long for the link, they go to the clipboard: paste them into the form. Sending it needs a GitHub account.
**Copy diagnostics** copies the same text. Issues are public: the diagnostics hold nothing personal, and any path in your storage is replaced by
"<user path>", but read them before you submit.

## Safety: everything can be put back

Hinge remembers the value of every system setting it finds before changing it.

- **Put everything back** (Settings › Safety) restores all of them at once. The list above it shows what Hinge
  changed and what it goes back to.
- **If Hinge crashes,** it puts back everything except what you chose to keep (brightness, keyboard, fixes). It
  offers "Apply my settings again" the next time it starts.
  It also writes the error to Downloads/PocketHinge-crash.txt: the time, the Hinge, Android and firmware versions,
  where in Hinge's code it failed and the error's message, with names, addresses and paths hidden (nothing else,
  and nothing is sent anywhere). It keeps the last three crashes; attach the file
  to a bug report.
- **If you uninstall Hinge** with root, a small watchdog restores everything within two minutes. Without root nothing
  can run after an uninstall: use Put everything back first.
- **After waking** the device, Hinge can apply the screen mode, touch lock and bottom brightness again (on by
  default).

## Bottom panel

Turn it on in Home or Panel. While a game or app runs on top, the bottom screen is the panel's: it shows over
whatever is there, AYANEO's launcher, a frontend's second screen or another app:

<p align="center"><img src="media/both-screens-panel.png" width="480" alt="Pocket DS with Raposa do Sol on the top screen and Hinge's bottom panel on the bottom one: 62 FPS with a target of 60, Pocket Nuts' AutoTDP holding, charging, 39 °C, battery 19 %, and tiles for Screenshot, Swap, Controller (Top), Screens, Touchpad and More"></p>
<p align="center"><sub>Game in the screenshots: Raposa do Sol by tibonev (MIT licence).</sub></p>

- **Quiet:** dim numbers only, with FPS, Pocket Nuts' AutoTDP state, power, temperature and battery time left. It
  never takes the controller from the game.
- **Touch** once to wake it; that first touch does nothing else. Tiles: Screenshot (hold for a one-time choice of
  screens), Swap, Controller, Screens (brightness, Bottom off), Touchpad, More (keyboard, Pocket Nuts, Pocket Bolts).
- **Guide** shows the game on top's guides, note, checklist and files, and adds to them with the panel's own keys.
  Guide links open in the panel. See Guides below.
- **Performance** sets Pocket Nuts' FPS target, mode, fan and overlay for the game on top.
- **Hide** hides the panel until the app on top changes. Hinge's notification can show it again.

The Pocket Nuts parts (AutoTDP state, Performance) need Pocket Nuts 0.9.8 or later.

<p align="center"><img src="media/controller-panel.gif" width="640" alt="The bottom panel's Controller tile switches between Top, where the pad stays on the game on top, and Follow, where it follows your touch"></p>

<p align="center"><img src="media/both-screens-performance.png" width="480" alt="Pocket DS with Pocket Nuts' full overlay over Raposa do Sol on top, and the panel's Performance tab on the bottom: FPS target 60, Balanced mode, AYANEO fan, Nuts overlay Full"></p>

When the game runs on the bottom screen and the top shows only the home screen, the panel goes on the top screen
instead, with its six tiles in one row above the tabs; Touchpad is off there, as the bottom screen is the game's, and
Screens offers Top off instead of Bottom off (with root). The same rules apply to whichever screen the panel is on.

It steps aside for an app that can use the other screen: dual-screen emulators (melonDS, Azahar and the other Citra
forks, Lime3DS, Cemu, SeedlessDS), apps with their own page there (Peanuts Native, PokeDaisy, 3comp), an app set to
open on the bottom (while a game runs on top), and any app you allow
with "Can use the other screen" on its page in Apps. Such an app keeps the other screen while it is on either screen.
A launcher or frontend (RetroHRAI, Jump, ZNeko, ES-DE, Cocoon and others) keeps it only while you browse in it: once
it starts a game, the panel takes the other screen, and when you are back in the frontend, its own view returns. A
frontend that opens on the bottom over the game and takes the controller there (Jump's game switcher) gets the bottom
until the controller is back on the top screen, except while the controller is locked to the bottom. The
panel also steps aside while Hinge is on top and while the keyboard or the touchpad is on. When it goes, an app it
covered is there again.
It is never in a screenshot of the bottom screen. With the Hinge helper on, AYANEO's launcher pages can't cover it;
without the helper they can, when one of them comes to the front.

## Guides

Open a guide link in the panel's Guide tab and, on a guide, map or chart page, tap **Save guide**:

- A text guide is saved exactly as written, header and notices included. A written (HTML) guide keeps its text, with
  a first line naming the guide, its author and its address. A guide split into pages is saved page by page: on the
  next page the button says "Save page 2 too".
- A map or chart is saved as the picture the page shows.
- Nothing is saved without your tap, and Hinge never fetches a guide's other pages by itself.

Saved guides are read on the bottom screen while you play:

- **Text:** A− and A+ change the size (kept per guide), **Find** searches with the panel's keys (⌄ hides the keys and keeps the matches; tap the search field for the keys again), **Sections** jumps to
  the guide's own headings, and the guide reopens where you stopped.
- **Maps:** drag to move, pinch or − and + to zoom, Fit to see it all; it reopens where you left it.

<p align="center"><img src="media/guide-find.gif" width="640" alt="The panel's Guide tab for Raposa do Sol: a saved text guide, a note and a checklist. The guide opens where reading stopped, Find searches “boost” with the panel's keys, and Next steps through 5 matches"></p>

Saved guides stay on the device, in Hinge's private storage, for your own reading: they are left out of backups and
device transfers and never shared. Guides on the top screen lists them and removes them; uninstalling Hinge removes
them too.

## Bottom keyboard

Turn it on in Input › Bottom keyboard. When a text field on the top screen has the focus, keys appear on the bottom
screen. They type into the top app, with accents for English, Portuguese and Spanish. The top app keeps the
controller. Turn off gives you your previous keyboard back.

<p align="center"><img src="media/keyboard.gif" width="640" alt="Android Settings search on the top screen and Hinge's keys on the bottom one: typing “font size” on the bottom screen fills the top search field, and the result appears"></p>

**Hinge keyboard keeps nothing you type, passwords included: no history, no suggestions, nothing sent anywhere.**

## Touchpad

Start it in Input › Touchpad or from the panel. The bottom screen moves a pointer on the top one, in one of two modes:

<p align="center"><img src="media/touchpad.gif" width="640" alt="The bottom screen as a touchpad in Mouse mode: a finger on the bottom moves the pointer on the top screen over Hinge's Guides list, a tap clicks Raposa do Sol, then its “Screen settings · RetroArch” link opens RetroArch's page"></p>

- **Mouse** (needs Shizuku or root): a real virtual mouse. Games with their own cursor (DOS games, for example) get
  mouse movement and clicks; elsewhere Android draws its pointer. One finger moves, a tap clicks, a two-finger tap is
  a right click, two fingers scroll. In RetroArch's DOSBox Pure, set the core option Mouse Input Mode to "Auto (virtual or direct)": both
  the pad and a touch on the top screen then move the DOS cursor. In "Touchpad mode" the game ignores the mouse, and
  the pad says so.
- **Touch**: Hinge's ring pointer. One finger moves it, a tap is a touch on the top screen where it points, two
  fingers scroll.

Pick the mode in Input › Touchpad, or switch while the touchpad runs with Mouse | Touch at the bottom left of the
pad. Mouse is the default when Hinge has Shizuku or root. Done, on the bottom screen, ends it, and so does turning
the screen off. Speed: Slow, Normal or Fast.

## Motion sensor

On firmware older than AYANEO's 20261226, the Pocket DS's motion sensor is set turned around: in games that aim with
motion, up and down are swapped, and so are left and right. With root, Input › Motion sensor offers to fix it. Firmware
20261226 sets it right by itself, and then the card doesn't show.

- Hinge reads the setting first and offers the fix only when it is exactly the turned one. It keeps a copy of the
  original, writes over the same file, reads it back and restarts the sensor: sound and motion stop for about a second.
- The fix stays after a restart, after Put everything back and after uninstalling Hinge. Undo, on the same card, puts
  back the setting this DS had. Undo it there before uninstalling if you want the old setting back.
- After a firmware update Hinge no longer offers Undo and never writes the old setting over what the firmware set.
- A game or emulator that corrects the sensor by itself comes out reversed after the fix: turn its own correction off.

## Automation

Other apps (Tasker, Key Mapper, frontends) can control Hinge. It is off by default; turn it on in Settings ›
Automation, which shows a token. Turning it off and on again makes a new token. Commands are ignored while the
screen is off or the device is locked.

Send a broadcast to the package `com.brumeh.pockethinge` with the action `com.brumeh.pockethinge.action.SET` and
string extras. The same action also opens an invisible screen for apps that can only start activities.

```
adb shell am broadcast -a com.brumeh.pockethinge.action.SET -p com.brumeh.pockethinge --es token k3f9-2mxq-7d8p --es controller top --es screenshot both
```

| Extra | Values | Needs |
|---|---|---|
| `token` | your token (required; dashes optional) | – |
| `screens` | `both`, `top` (bottom off), `bottom` (top off) | shell |
| `controller` | `top`, `bottom`, `follow` | shell |
| `brightness_top` | `0`–`100` | shell |
| `brightness_bottom` | `0`–`100` | root |
| `bottom_touch` | `on`, `off` | root (without root: taps blocked, edge Back still works) |
| `swap` | `true` | shell |
| `close_bottom` | `true` | shell |
| `panel` | `show`, `hide` | Display over other apps or the Hinge helper, panel on |
| `screenshot` | `top`, `bottom`, `both`, `auto` | shell |
| `file` | `one`, `two` (with `both` or `auto`) | – |

Keys apply in the order of this table, whatever order you send them in. The screenshot is taken last, so it shows
the result of the rest. If one key is unknown, has a bad value or needs access Hinge doesn't have, nothing in that
command is applied. The same happens if a swap would have to close an app that can't move between screens.
Settings › Automation lists the last five commands and what came of each.

## Updating

When a new version is out, an Update card shows on Home and in Settings. Tap Update: Hinge downloads the
new version, checks that it is a newer Pocket Hinge signed like the one you have, and installs it over this one. Your
settings stay.

With Shizuku or root, Hinge gives itself permission to install the update. Without them, Android asks:

1. The first time, Android says it isn't allowed to install unknown apps from this source. Tap Settings, turn on
   "Allow from this source" for Pocket Hinge, go back to Hinge and tap Update again.
2. Android may ask you to confirm the update. Confirm it.
3. Google Play Protect may then show "App scan recommended". Choose to scan the app; once Play Protect says the app
   looks safe, the update goes on. Don't turn Play Protect off to update Hinge.

With Shizuku or root, or with "Display over other apps" allowed, Hinge opens again by itself after the update. Without
them it may only show the notification "Updated to … Tap to open", and only if Android lets Hinge show notifications.
