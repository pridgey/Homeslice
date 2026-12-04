# Homeslice (v0.1)

A deliberately small launcher for the Xiaomi 18 Fold. It has a normal home grid and a normal app drawer, and one new idea: when another app window covers part of the screen, the home screen and drawer move into the space that's left. Everything it sees is logged, so we can learn how HyperOS handles side, split and floating windows before building more.

## What's in v1

- **Home grid.** Pinned apps flow into as many columns as fit the space. Long-press an app in the drawer and choose *Add to home*.
- **App drawer.** Swipe up on home or tap *Apps*. It has search (Enter opens the top match) and shows apps from every profile, including work and private space. Pull the handle down, press Back or press Home to close it.
- **Long-press menu.** App shortcuts, add to or remove from home, App info, Uninstall.
- **Occlusion-aware layout.** An accessibility service reads where other windows are. The launcher picks the largest uncovered rectangle and animates its content there. It falls back to full width if tracking is off or the free space is under 200 × 240 dp.
- **Logging.** Lifecycle, configuration, window metrics, fold state, insets, the full window list, layout decisions, app changes, launches, crashes, plus markers you add by hand.
- **Debug panel** (the *Debug* button on home). Tracking status, switches, quick markers, log viewer, log export.
- **Window outlines overlay.** Orange marks windows being avoided, green the launcher's own window, grey anything else, and a dashed blue line the area the launcher chose.

## Get the APK

Every push to `main` publishes a GitHub Release (`v0.1.<run number>`) with the APK attached; see the Releases page. Pushes to other branches build the APK as a run artifact only (Actions tab → run → Artifacts).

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
