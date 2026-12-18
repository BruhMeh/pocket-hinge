# Pocket Hinge guide

Pocket Hinge makes the AYANEO Pocket DS's two screens and its controls work as one device. It runs only on the
Pocket DS.

## Access

Some features need more access than a normal app has. Hinge asks for it once, during setup, and tells you what
each part unlocks. Everything else keeps working without it.

| Access | What it unlocks |
|---|---|
| Shell (AYANEO's root daemon, or Shizuku) | Controller lock, screen modes, top brightness, screenshots, moving apps between screens, touch fixes, the bottom panel |
| Root (AYANEO's root daemon or Magisk) | Bottom brightness, the full bottom touch lock, dimming the bottom screen while the panel is quiet |
| Hinge helper (Accessibility) | Opening each game on the screen you chose, the touchpad, keeping the bottom panel above AYANEO's launcher pages |
| Display over other apps | The bottom panel (when the helper is off), keyboard keys, bottom tint, touch lock without root |
| Hinge keyboard | Typing on the bottom screen into the app on top |

A control that needs access you haven't given is greyed out, with the reason next to it.

## Sections

- **Home:** what each screen shows; Screenshot both, Swap screens, Bottom off… and Close bottom app; the
  controller lock; Pocket Nuts' state; the bottom panel switch.
- **Input:** which screen the controller drives (Top, Bottom or Follow touch); the bottom keyboard; the touchpad.
- **Screens:** brightness for each screen or the same on both; a light tint over the bottom screen; one screen off;
  what a screenshot captures and how it is saved.
- **Games:** the apps you played, and which screen each one opens on.
- **Touch:** tests for the bottom touch screen (latency, accuracy, ghost touches), the bottom touch lock, and two
  lasting fixes (top refresh rate, the edge-Back strip).
- **Panel:** the bottom panel's settings.
- **Settings:** access, Safety, extras, automation, updates.

Hinge's pages always open on the top screen, so the game keeps playing when another app opens Hinge from the bottom.

## Volume keys

With AYANEO's dual-screen volume on (its Dual Screen settings), the volume keys change the volume of the screen
you touched last, whatever the controller lock says. Touching AYANEO's bottom page or an app on the bottom sends
them to the bottom; touches on Hinge's bottom panel do not, so while the panel covers the bottom they stay on the
game on top. Bringing the game to the front again brings them back to the top.

## Screen off

You can turn one screen off from Screens, Home or the bottom panel. Before anything turns off, Hinge tells you every
way back:

- **Undo** for 15 seconds. Unless you choose Keep, both screens come back on by themselves. When you turn the bottom
  off from the bottom panel, Keep and Undo appear at the foot of the top screen.
- **Both screens on** in Hinge, on the screen that stays on, and in Hinge's notification.
- If Hinge stops, both screens come back on: within 5 seconds with root, otherwise the next time Hinge starts.

## Safety: everything can be put back

Hinge remembers the value of every system setting it finds before changing it.

- **Put everything back** (Settings › Safety) restores all of them at once. The list above it shows what Hinge
  changed and what it goes back to.
- **If Hinge crashes,** it puts back everything except what you chose to keep (brightness, keyboard, fixes). It
  offers "Apply my settings again" the next time it starts.
- **If you uninstall Hinge** with root, a small watchdog restores everything within two minutes. Without root nothing
  can run after an uninstall: use Put everything back first.
- **After waking** the device, Hinge can apply the screen mode, touch lock and bottom brightness again (on by
  default).

## Bottom panel

Turn it on in Home or Panel. While a game runs on top and the bottom screen shows only AYANEO's launcher, the panel
sits over the launcher:

- **Quiet:** dim numbers only, with FPS, Pocket Nuts' AutoTDP state, power, temperature and battery time left. It
  never takes the controller from the game.
- **Touch** once to wake it; that first touch does nothing else. Tiles: Screenshot (hold for a one-time choice of
  screens), Swap, Controller, Screens (brightness, Bottom off), Touchpad, More (keyboard, Pocket Nuts, Pocket Bolts).
- **Performance** sets Pocket Nuts' FPS target, mode, fan and overlay for the game on top (needs Pocket Nuts).
- **Hide** hides the panel until the app on top changes. Hinge's notification can show it again.

The panel steps aside when a dual-screen game uses the bottom screen, and while the keyboard or the touchpad is on.
It is never in a screenshot of the bottom screen. With the Hinge helper on, AYANEO's launcher pages can't cover it;
without the helper they can, when one of them comes to the front.

## Bottom keyboard

Turn it on in Input › Bottom keyboard. When a text field on the top screen has the focus, keys appear on the bottom
screen. They type into the top app, with accents for English, Portuguese and Spanish. The top app keeps the
controller. Turn off gives you your previous keyboard back.

**Hinge keyboard keeps nothing you type, passwords included: no history, no suggestions, nothing sent anywhere.**

## Touchpad

Start it in Input › Touchpad or from the panel. The bottom screen moves a pointer on the top one:

- One finger moves the pointer.
- A tap clicks.
- Two fingers scroll.

Done, on the bottom screen, ends it, and so does turning the screen off. Speed: Slow, Normal or Fast.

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
