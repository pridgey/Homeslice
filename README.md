# Homeslice (v0.1)

A deliberately small launcher for the Xiaomi 18 Fold. It has a normal home grid and a normal app drawer, and one new idea: when another app window covers part of the screen, the home screen and drawer move into the space that's left. Everything it sees is logged, so we can learn how HyperOS handles side, split and floating windows before building more.

## Features

- **Folded and unfolded homes.** Two separate home layouts, one for the cover screen and one for the inner screen, chosen from the phone's posture. Or set *Same home everywhere* to use the folded home on both (your unfolded layout is kept). *Add new items to both homes* is on by default, and removing something only affects the home you're on. When Homeslice gets half the inner screen, it shows either the folded home or a mini, scaled-down unfolded home. In edit mode, the Unfolded | Folded toggle shows the other home at its real proportions so you can edit it without folding the phone. Settings can copy one layout over the other.
- **Move and resize.** Long-press an app and keep holding to drag it; drop it on another icon to swap. Long-press a widget and choose *Edit home screen* to move anything, resize from the corner dot, or remove items. *Fine placement* snaps to half cells. *Allow overlapping* lets widgets layer, with *Bring to front* and *Send to back*. *Lock layout* stops accidental drags.
- **Widget customization.** Long-press any widget and choose *Customize* to set its background (glass, surface, accent, tint, dark or light), background opacity, corner radius, padding, margin, outline, shadow, overall opacity, and content scale for app widgets. Changes show live. With *Match all widgets* on, one shared look restyles every widget; turn it off to give a widget its own.
- **Widget stacks.** *Stack another widget here* turns a widget into swipeable pages, with optional auto-rotate. Remove pages from the same menu.
- **Built-in widgets.** Clock (digital, stacked, analog, date-first, minimal), Weather (Open-Meteo, no account; set the city in Customize), Agenda (calendar), Photo, Note, Battery (ring, bar or text) and Search. Text colour, alignment and weight can be set on each. App widgets with their own settings get *Widget settings*.
- **Icon styles.** Icon packs in the ADW format (anything that works with Nova or Lawnchair), seven shapes for adaptive icons, themed (monochrome) icons tinted to the wallpaper, matching plates for legacy icons, icon size, and labels on/off for home and drawer.
- **Hidden apps.** Long-press an app, *Hide from app drawer*. Unhide from settings. Hidden apps can still be found by search (switchable).
- **Side by side.** Long-press an app: *Open side by side* suggests apps you've used next to it (learned from the window list) or open often, or lets you choose one from the drawer. Homeslice opens the first app, asks the system for split screen, then opens the second in the other half. Needs window tracking on.
- **Homeslice wallpaper.** Plays behind the home screen and drawer (HyperOS won't let other apps set a live system wallpaper): a playlist of your photos, videos (silent, looping, cropped to fill the screen) and original animated scenes (Aurora, Waves, Lava, Drift, Stars) in your Material You colours or preset palettes. It can change on a timer, when the screen turns on, or when you fold or unfold, with a crossfade, and it can be dimmed. Motion runs at 30 or 60 fps, pauses whenever the wallpaper isn't visible, and can freeze in battery saver. Set it up in Settings › Wallpaper.
- **Unfold animation.** When you fold or unfold, home items glide from where they were on the old screen to their place on the new one, staggered outward from the centre, and the Homeslice wallpaper zooms with them. It also zooms gently as the app drawer opens.
- **Home styles.** Each home (folded and unfolded) can be a Grid, a Niagara-style List (big-text favourites; touching the letter strip opens the full A–Z list with a wave scroller), or Windows Phone-style Tiles (small/medium/wide, tilt on press, live clock/calendar/photo tiles that flip).
- **App drawer.** Search matches word starts, initials ("gm" → Google Maps) and small typos; a Frequently used row learns from your launches; web and Play Store search when nothing (or not just an app) matches. The long-press menu shows the app, its shortcuts with their own icons, side-by-side suggestions and options.
- **Gesture navigation on HyperOS.** HyperOS forces buttons when a third-party launcher is home. Settings › Gesture navigation turns on Homeslice's own gestures (swipe up for Home, swipe up and pause for Recents, swipe in from a side for Back, swipe along the bottom for the previous app), handled by the accessibility service. To hide the button bar too, run once: `adb shell pm grant com.pridgey.homeslice android.permission.WRITE_SECURE_SETTINGS`. Homeslice hides the bar again if HyperOS brings it back, and shows it again if the service stops.
- **Occlusion-aware layout.** When another window covers part of the screen, home and the drawer move into the space left.
- **App drawer** with search, a sheet that follows your finger, and the zoom-from-icon launch animation.
- **Logging and a debug panel** (Settings › Debug and logs) for working out what HyperOS does.

## Get the APK

Every push to `main` publishes a GitHub Release (`v0.1.<run number>`) with the APK attached; see the Releases page. Pushes to other branches build the APK as a run artifact only (Actions tab → run → Artifacts). CI builds the release variant with R8, which is much smoother than a debug build.

**One-time signing setup:** run `scripts/setup-signing.sh` (needs `keytool`, `openssl` and an authenticated `gh`). It creates a signing key in `~/.android/homeslice-signing/` and stores it in the repo's Actions secrets. Until then, CI builds use a throwaway key and each new APK has to be installed fresh (uninstall first). Keep a backup of that folder: lose the key and you'll have to reinstall.

Build locally (needs JDK 17 and the Android SDK):

```sh
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

Then make it the home app. On first launch Homeslice asks Android to make it the default home app; if you skip that, a banner on the home screen and the debug panel both have a **Set as home** button. If HyperOS blocks the request, the button opens *Default apps › Home app* instead. With USB debugging on, this also works from a computer:

```sh
adb shell cmd package set-home-activity com.pridgey.homeslice/.MainActivity
```

## Turn on window tracking

1. *Settings › Additional settings › Accessibility › Downloaded apps* (the path varies slightly by HyperOS version), then turn on **Homeslice window tracking**. The debug panel has a shortcut.
2. If the switch is greyed out, open the app's App info, tap the three-dot menu and choose **Allow restricted settings**, then try again. Installs from Android Studio usually aren't restricted; sideloaded APKs are.
3. Stop HyperOS from killing the service: in the app's App info, turn on **Autostart** and set **Battery saver** to **No restrictions**.
4. Check that the debug panel says *Window tracking: on*. If it ever flips to off on its own, the log records `A11Y service unbound`, which tells us HyperOS stopped it.

## Keep an escape hatch

Leave the stock launcher installed. If anything goes wrong, *Settings › Apps › Default apps › Home app* switches back. Gesture navigation may behave oddly with a third-party launcher on HyperOS, and that's one of the things we're here to find out.

## First test session

Turn on *Show window outlines*, then work through these, tapping the matching quick marker in the debug panel before each one:

| # | Do this | What we learn |
|---|---|---|
| 1 | Unfold, fold, unfold again on the home screen | Whether fold changes arrive as config changes, what WindowManager reports for the hinge, and how the window metrics change |
| 2 | Open an app, put it **on the side** the way you normally do, then go home | Whether HyperOS's side mode is split screen (the launcher itself gets narrower), a floating window over the launcher, or something else. **This is the key test.** |
| 3 | Same as 2, then open the drawer | Whether the drawer lands in the free area and stays usable |
| 4 | Start a real split screen with two apps, then press Home | What HyperOS does to the launcher in split mode |
| 5 | Open a small floating window, move it around, resize it | How often window bounds update and whether the reflow keeps up |
| 6 | Start picture-in-picture video (YouTube, Maps navigation) | Whether PiP gets ignored correctly with "ignore small windows" on, and avoided with it off |
| 7 | Rotate the unfolded phone | Rotation and inset handling |
| 8 | Use the cover screen for a minute | Cover-screen metrics, whether the launcher behaves there |

Then **Export log** and send me the file. Watch for entries tagged `WIN` (raw window lists, each with the reason it was taken), `LAYOUT` (what the launcher decided), `CONFIG` and `FOLD`.

## Code map

```
app/src/main/java/com/pridgey/homeslice/
  LauncherApp.kt            app start-up, crash logging
  MainActivity.kt           home activity: lifecycle, config, window metrics and fold logging, log export
  log/EventLog.kt           logcat + in-app buffer + per-session file (last 10 kept)
  apps/AppRepository.kt     app list (all profiles), icon cache, launch, shortcuts, uninstall
  home/HomeStore.kt         pinned apps
  settings/LauncherSettings.kt  debug switches
  occlusion/OcclusionService.kt  accessibility service: window list snapshots
  occlusion/WindowSnapshot.kt    window model + shared state
  occlusion/LayoutPlanner.kt     which windows count, largest free rectangle, fallbacks
  ui/LauncherRoot.kt        wires it together, animates content into the chosen area
  ui/HomeScreen.kt, AppDrawer.kt, AppTile.kt, DebugPanel.kt, DebugOverlay.kt, Theme.kt
```

### How the layout decision works

`LayoutPlanner.plan` only avoids a window if all of these are true:

- It belongs to another app.
- It's an app window or the split-screen divider.
- It overlaps the launcher.
- It's on the same display and above the launcher's own window.
- It covers less than 95% of the launcher. Anything bigger means the launcher isn't really visible.
- It isn't tiny, if *ignore small windows* is on. Tiny means under 6% of the launcher's area.

The planner then picks the largest rectangle that overlaps none of the avoided windows. Every decision, including which windows were skipped and why, is logged as a `LAYOUT` entry.

## Known limits in v1

- Home grid icons can't be reordered by dragging yet; they appear in the order you pin them. If you pin more than fit, the extra rows are cut off.
- No widgets, folders, dock, icon packs or wallpaper picker.
- Third-party launchers can't replace the system Recents screen. That's an Android limit, not ours.
