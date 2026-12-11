# Chromecast App: Project Notes

Status: phone remote built (untested on a TV). TV browser + phone trackpad prototype installed and tested on the Chromecast itself (11/10): Android 14, Widevine L1, 25 of 25 live checks pass. The phone app has not been tried against the real TV yet. Home-screen widget and new browser features (TV player, ad lists, zoom, split view, site helpers) built 11/12, not yet run on a device.

## Device

- Chromecast with Google TV, now on Android 14 (auto-updated, confirmed 11/4; was Android 12). Design and test against Android 14 only. The Android 12 baseline is gone.
- Small storage, little RAM. Any TV-side app must stay light.
- Stack chosen: native Android TV (Kotlin).
- Phone: Android (confirmed 11/4). Phone app can be Kotlin; Quick Settings tile, widgets and share target are available.

## Problems to solve

1. Too few apps available.
2. No usable browser. The Chromecast with Google TV ships without one, and a D-pad is poor for browsing.

## Feature ideas

### Phone as remote
- Remote with app shortcuts, a keyboard that types into TV search boxes, voice-to-text, swipe trackpad.
- Macros ("Movie night": open an app, set volume, dim lights via Home Assistant).
- Send to TV from the phone's share sheet (links, photos, videos).
- Wake and power through HDMI-CEC and the network.
- Uses the Android TV Remote protocol (needs a pairing code on first use).

### Browser (WebView)
- A WebView is Android's embedded Chrome engine with no browser interface, so we build the address bar, tabs, bookmarks and the rest.
- Can do: modern sites, web video, custom user-agent, navigation interception, popup and new-window control, JS injection (for the phone-driven cursor), downloads, uploads.
- Can't or won't: Chrome extensions (ad blocking must be built in), account sync, guaranteed DRM playback (needs a Widevine test on the device), fast performance on heavy pages. Some sites block WebViews.
- Phone becomes trackpad and keyboard. Also: send page from phone, reader mode, video mode, Bluetooth mouse and keyboard, cast-tab shortcut.

### App shortage
- Web apps as home-row tiles (full-screen WebView with a TV user-agent).
- Sideload manager (APK from URL or phone, version tracking; needs "install unknown apps" granted once).
- Phone-app compatibility launcher, using the phone as touch input (hit and miss).
- App availability check (TV app, web fallback, or cast).
- Cast and mirror shortcut.

### TV-side utilities
- Storage and app manager, cache cleaner, unused-app finder.
- Custom screensaver or dashboard (clock, weather, photos, calendar, smart-home).
- Network speed and Wi-Fi checker.
- Unified launcher row.
- Health monitor (temperature, RAM, storage).

### Other
- Unified watchlist and universal search.
- File transfer, local media player (SMB, DLNA, USB, subtitles), clipboard sync.
- Smart-home hooks (Home Assistant).
- Parental controls and screen time (via ADB).
- Backup of settings and app list (useful before the OS update).

## Constraints

- No root: no system-setting changes beyond what ADB allows.
- Sideload with ADB unless published to the Play Store.
- Low RAM: browser plus background work will be slow.
- The browser will not replace Chrome. Aimed at reading, search and light browsing.

## Decisions so far

- Suggested first version: phone remote (app shortcuts, keyboard, trackpad), send-to-TV, storage cleaner.
- Suggested priority: (1) remote with trackpad and keyboard, (2) WebView browser with send-to-TV, (3) web-app tiles, (4) sideload manager and storage cleaner, (5) smart-home and the rest.
- Riskiest piece to prototype first: browser plus phone trackpad (DRM, cursor feel).
- A streaming-site link (flixmomo) was proposed as a test target. Not used: it looks like an unlicensed streaming site, and the project won't be tuned for pirated streams. Those sites also tend to have malicious redirects.
- Test targets instead: YouTube, free legal services (Tubi, Pluto TV, Plex free tier), own pages, local media servers (Jellyfin, Plex).

## Research findings (2026-11-04, five parallel research passes)

- The pending update is very likely Android 14. On this box it makes Wireless debugging off by default, random ports, and a `tcpip 5555` switch that does not survive reboot. Any ADB-based feature must survive that, or the update should wait until the ADB flow is proven on Android 12.
- Android TV Remote v2 protocol covers keys, text, voice, deep links and wake keys with no TV-side RAM cost. No maintained Kotlin library; port from androidtvremote2 (Python).
- TV Bro (open source, WebView or GeckoView, ad blocker) is a candidate base for the browser instead of writing one from scratch. Cursor quality unverified.
- Do not build, install instead: SmartTube (gray area, YouTube ToS), android-airplay-server (AirPlay), TvOverlay (notifications), official Jellyfin client, Moonlight.
- Silent install works only for updating apps the installer installed itself. First installs always prompt.
- Unverified, test on the box first: Widevine level in WebView, Wireless debugging on the current build, `pm trim-caches`, `dumpsys thermalservice`, CEC from app, ADB in standby, whether Google's 2026 sideload verification covers TVs.

## Open-source survey (11/12)

- Sources: GitHub search (~250 Android TV / Google TV / Chromecast repos), the Awesome-Android-TV-FOSS-Apps list, and READMEs of the closest projects. Star counts on some repos look inflated; not used as a quality signal.
- Closest to this project: man15h/tellyscope (GPL-3.0, phone app over ADB: apps, installs, files, debloat with undo, remote), HoangTran0410/tv-remote (MIT, remote v2 plus ADB: TV picture on phone, kids limits, DNS filter, cache clean, scenes, widget, tiles), souravkl11/android-tv-remote (Kotlin remote v2 with QS tile), Seagey/couch-tv (MIT, home screen plus phone remote, "put on X").
- Browser ideas: m-salehi-v/mrowser (MIT) sniffs HLS/DASH/MP4 from the WebView and plays it in ExoPlayer for better A/V sync, with a subtitle timing nudge, filter-list ad blocking and system-browser registration. GeckoView browsers (ShowFox, FluxTV) run uBlock Origin, so extensions are possible with GeckoView, at the cost of a much bigger app and more RAM. Both are unproven prototypes.
- Chromecast warning (from cleanyourtv): disabling the stock Google TV launcher on a Chromecast breaks phone casting, and the setup wizard can take Home and crash-loop. Any custom home screen must not disable the stock one.
- SponsorBlock without touching the TV: iSponsorBlockTV / CastSponsorSkip drive the official YouTube app over YouTube's Lounge protocol from another device. Undocumented API; pairings broke in April 2026.

## Phone remote app (built 11/4, not yet tested on real hardware)

- Code: `phone/` (Kotlin, Jetpack Compose, minSdk 26). Package `app.tvremote.phone`.
- Build: `./gradlew :phone:assembleDebug` → `phone/build/outputs/apk/debug/phone-debug.apk` (~12.7 MB).
- Install (phone plugged in, USB debugging on): `adb install -r phone/build/outputs/apk/debug/phone-debug.apk`.
- Tests: `./gradlew :phone:testDebugUnitTest`, 9 tests, including pairing and the remote session against a fake TV over real TLS. The pairing hash is checked against Python's androidtvremote2 formula.
- Uses the Android TV Remote v2 protocol directly (no ADB). Protobuf is hand-encoded, so there is no protobuf dependency. The client certificate is made with BouncyCastle and stored in app storage; the TV certificate is pinned on first connect.
- Features: TV discovery (mDNS) plus manual IP, pairing with the code on the TV, D-pad, touchpad, power/home/back/settings, media keys, volume (the phone's volume buttons too), live keyboard, voice typing via the phone's speech recognizer, app shortcuts (editable deep links), and "Share → Open on TV".
- Not built yet: Quick Settings tile, macros, voice streamed to the TV assistant. (Home-screen widget built 11/12, see below.)

### Volume keys did nothing (found and fixed 11/10)

- Cause: the Chromecast ("Bedroom TV", sabrina, Android 14) had HDMI-CEC volume control switched off (`volume_control_enabled: 0`, default 1; CEC itself was on and the TV answers it). With it off the Chromecast ignores volume keys that don't come from its own remote, including the phone app's. The TV's Settings ▸ HDMI-CEC page has no volume toggle, so it can't be changed from the TV menu. Likely cause: setting up the remote's IR volume buttons turns CEC volume off (not confirmed).
- Fix applied on the Chromecast over adb: `adb shell cmd hdmi_control cec_setting set volume_control_enabled 1`. Undo with `... 0`. Check with `adb shell dumpsys hdmi_control | grep -i volume_control`. Re-running Google TV's "Set up remote buttons" may switch it off again.
- Verified: with it on, the phone app's volume down, up and mute each send `<User Control Pressed>` (Volume down / up / mute) to the TV and the TV acknowledges; with it off nothing is sent.
- Side effect to check: with it on, the Chromecast remote's own volume buttons could step twice (IR plus CEC). Not tested.
- App changes: the "Vol 0" in the header was a made-up default, since the Chromecast sends no level or maximum, so it's gone. The TV's volume message field 4 was 0 with CEC volume off and 1 with it on; the Remote tab shows a note under the volume keys when it is 0. The Chromecast never reports a volume number, so none is shown.
- Network note: adb to the Chromecast needs the Mac on the same Wi-Fi.


## TV browser + phone trackpad prototype (built 11/10)

- Code: `tv/` (Android TV app, plain Views, ~950 KB APK), `protocol/` (shared JVM module: wire format, auth, server, client, URL rules, blocklist), trackpad screen in `phone/` (menu ▸ TV browser).
- Build: `./gradlew :tv:assembleDebug :phone:assembleDebug`. Install the TV app on the Chromecast with `adb install -r tv/build/outputs/apk/debug/tv-debug.apk`. Launch: `adb shell am start -n app.tvremote.tv/.BrowserActivity`.
- How it works: the TV app runs a WebView with an on-screen pointer and listens on TCP 8765 while it is on screen. The phone sends cursor moves, taps, two-finger scroll, typed text and navigation. The phone app's "Open the browser on the TV" button starts it through the existing remote link (`tvbrowser://home`). Any web link shared to the TV also opens in it, since it registers for http/https.
- Pairing: 6-digit PIN shown top right on the TV (Menu key toggles it while connected). Challenge-response, 5 wrong tries lock for 30 s, doubling. Traffic was not encrypted in this first version; fixed 11/15, see "TLS on the browser link" below.
- Browser policy: popups without a click blocked, automatic cross-site redirects blocked (phone shows "Blocked X, tap to allow"), only http/https load, seed ad-host blocklist (`tv/src/main/assets/blocklist.txt`), desktop user agent on by default, up to 5 tabs.
- TV D-pad also works: arrows move the pointer, OK clicks, Back goes back.
- Tests: `protocol` 22 and `phone` 19 JVM tests pass (gesture feel, wire format, auth, lockout, oversized input, real sockets). Live run on a Samsung SCG22 (Android 16, Widevine L1): 24 of 24 checks pass over the real protocol (hover, click, typing, scroll, popups, redirects, blocked schemes, ad host, desktop toggle, lockout).
- Chromecast results (11/10): reports Widevine L1; all protocol checks pass there, including hover, click, typing, scroll, popups, redirects, blocked schemes, ad host, desktop toggle, lockout and Enter-submits-form. One real bug found only on Google TV: the raw Backspace key emptied the whole field (the Android TV emulator did the same). Backspace is now a scripted one-character delete with the key as fallback.
- Not verified: a real phone-app-to-TV session with finger gestures (the two apps ran separately), cursor feel by hand, actual DRM video playback (only the Widevine level and the start-page capability check), page speed on heavy sites, downloads, file uploads.
- Known limits: no encryption (fixed 11/15), global lockout, seed blocklist only, a click-initiated popup still opens a tab, the layout assumes a landscape TV.

## Phone-side video controls, speed menu, scroll strip (built 11/10)

- Video controls live only on the phone; the TV shows just the video. While a video is full screen on the TV, a floating **Video** button appears over the trackpad (top right). It opens a bottom sheet over the browser screen with: title, scrubber with times, play/pause, back and forward 10 s, TV volume down / mute / up (sent through the remote link), playback speed, Exit full screen. No screen switching.
- Speed: a menu of standard speeds (0.5, 0.75, Normal, 1.25, 1.5, 2) instead of a cycling key. The old key cycled from the last reported rate and the wire format rounded to one decimal (0.75 became 0.8, 1.25 became 1.3), so quick taps skipped speeds. Both fixed; speed now travels with two decimals.
- How it works: `tv/.../VideoBridge.kt` injects a document-start script into every frame (so players inside cross-origin iframes work) and talks to it over a WebView message listener. If a page's player can't be reached the phone still learns the TV is full screen, and play/pause falls back to the media key. Needs WebView with frame-wide scripts (the Chromecast has 156).
- Scroll strip: a separate strip beside the trackpad. Drag up or down with one finger to scroll (dragging down scrolls down, like a scrollbar); tap its arrows to move about a screenful. Two-finger scrolling on the trackpad still works.
- Canvas frames added or updated: "Browser: video controls (sheet over the trackpad)", "Browser trackpad: Video button (full screen on TV)", "Playback speed menu (overlay)", and the scroll strip on both trackpad frames.
- Verified on the Chromecast over the control protocol (44 of 44 checks: find the video before and after full screen, direct and inside an iframe, pause, resume, seek, skip, mute, exact speeds, exit full screen, still controllable after 5 s paused) and on the phone (Video button appears on full screen, sheet opens, speed menu, quick speed changes end on the last choice, scroll strip drags and arrows scroll the TV page the right way).
- Not verified: DRM-protected players (their video element may hide its position), live streams, YouTube's own player UI.
- Speed snapping back (reported 11/10, fixed in `VideoBridge.kt`): on sites whose player keeps its own speed setting (the reported symptom: always back to 1.25), setting `video.playbackRate` was undone by the page. The TV script now calls the player's own `setPlaybackRate` when the video sits inside YouTube's `#movie_player`, sets the element's rate, and for 8 s undoes any other change to that video's rate (at most 20 times). Checked only in a Node simulation of the script (plain page, page that resets once, YouTube-style API): the old script ends at 1.25 on the resetting page, the new one at the chosen speed. Not checked on the TV or a real site. A page that fights every change still wins after 20 tries.

### Volume re-check (11/10, later)

- Chromecast CEC volume control is still on (`volume_control_enabled = 1`, CEC on). From the phone app's keys and the phone's own volume buttons, the Chromecast sends `<User Control Pressed>` Volume up / down / mute to the TV and the TV acknowledges each one at the HDMI link; it never replies with Feature Abort.
- Not verifiable from here: whether the TV then changes its volume (TVs don't report it over CEC). The TV's EDID maker is the generic ID "UTV", it reports no name or vendor over CEC, and the phone has no IR blaster. If the TV doesn't show a volume bar when you press volume, it probably ignores CEC volume from a playback device; options are the TV's own remote, or an IP control path if it is a smart TV (needs the model).

## History (TV) and Watch notes (phone) (built 11/10, not run on a device)

- **History** is on the TV browser start page: newest first, 8 shown, "Show all" for up to 60, remove one, "Clear history" with a second click to confirm. Stored in app-private SharedPreferences on the TV (`history`, up to 200 pages, one entry per address without the #fragment). Code: `tv/.../History.kt`, `HomeContent.kt` (HTML), `tv/src/main/assets/home.html`.
- History is recorded in `Tab.kt` on `doUpdateVisitedHistory` (so single-page sites like YouTube count) and titled from `onReceivedTitle`. The start page, Reader view and error page are never recorded. There is no private mode.
- Start page edits: links to `https://tvbrowser.invalid/x/...` (`hdel`, `hclear`) are intercepted in `shouldOverrideUrlLoading`, only while the tab is showing the start page, then the History section is swapped in place with `Tab.refreshHome`. No JavaScript bridge was added.
- **Notes live on the phone, not on the TV** (the TV start page has no Watching section and the `W` command is gone). The phone's bottom navigation is now Remote, Type, Apps, **Browser** and **Notes**. The Browser tab is the old trackpad screen (its menu no longer has "Back to the remote"; Back goes to the Remote tab, and switching tabs drops and later re-opens the link to the TV browser). The Notes tab is plain text: each show's name, then its notes as small "S2 E4 · 12:34 · 2 days ago" lines with the text under them. Tap a note to edit or delete it (two taps), tap a show's name to add another for it, plus in the header adds one by hand.
- Stored in the phone's SharedPreferences file `watch_notes` (up to 300). Code: `phone/.../data/WatchNotes.kt` (store, `groupByShow`), `ui/NotesScreen.kt`, `ui/QuickNote.kt` (`NoteSheet`, shared by new, edit and quick note), tabs in `ui/RemoteScreen.kt`.
- **Quick note** is only in the video panel (the floating Video button, shown while a video is full screen on the TV), not in the trackpad's key row. The sheet guesses show and episode from the page title (`guessEpisode` in `protocol/.../Watch.kt`, e.g. "Severance Season 2 Episode 4" gives Severance, S2 E4), offers "At 23:10" (video time from when the sheet was opened; not for live streams), and a note. Empty note text just marks the episode watched. The page address from the TV's STATE line is saved with the note.
- Tests: `protocol` WatchTest (10) and `phone` WatchNotesTest (4: grouping, ordering, last episode, resume link) pass; both APKs and the TV APK build. The phone build was installed on the SCG22 with adb.
- Not verified: anything on a device. The device tool refuses the SCG22 ("Android Emulator is missing"), so the Browser and Notes tabs, the sheets, saving from the video panel, and History on the start page have not been seen running.
- Known limits: the show/episode guess is a heuristic (a title like "S02E04 - Episode name | Site" guesses the episode name as the show; edit it in the sheet); renaming a show changes one note at a time; notes are not backed up or synced; the Doop canvas has no frames for these screens yet.

## Review pass (11/10, built, not run on a device)

Read all three modules and fixed what could be fixed without a device. Unit tests pass (protocol 37, phone 28), all APKs build. Nothing here has been seen running; adb showed the SCG22 as "unauthorized", so the builds are not installed.

Phone fixes:
- The tab bar hides while the keyboard is open, and tab content no longer leaves room for the system navigation bar twice (`RemoteScreen.kt`). Before, the Browser and Type tabs lost about a tab bar's height above the keyboard.
- Browser PIN keypad uses 54dp keys (`CodeEntry(keyHeight)`), because with the tab bar under it the 64dp keypad was taller than the SCG22's screen by my arithmetic.
- "Open the browser on the TV" stops spinning after 20 s and is disabled, with an explanation, when the remote isn't connected (it was a silent no-op with an endless spinner).
- A browser link that was working and dropped is retried up to 3 times, and again when the app returns to the foreground (`LinkState.Failed.dropped`).
- "Forget this TV" asks first.
- Notes: tapping a show's name starts a note with the next episode filled in ("+ S2 E5"; `nextEpisode` in `Watch.kt`).

TV fixes:
- Error page keeps the real address in the bar and on the phone, and Reload retries it (`Tab.failedUrl`, `Tab.reload()`). Reload also works from Reader view (back to the page) and the start page.
- Certificate errors show the error page instead of a blank one (`onReceivedSslError`; still never proceeds).
- A link sent to the TV at the 5-tab limit opens in the current tab instead of being dropped.
- TV remote D-pad: pushing the pointer against the bottom 6% of the screen, or the very top, scrolls the page.

Looked at and left alone: no TLS on the browser control channel (open decision), downloads unsupported, the address bar clears on focus instead of offering the current address for editing, video controls only while full screen, switching phone tabs drops and re-opens the browser link.

## Widget and browser additions (built 11/12, not run on a device)

No phone or TV was attached (adb listed none), so none of this has been seen running. Builds, unit tests (protocol 47, phone 28) and Android lint (no errors) pass.

**Home-screen widget (phone).** Quick Settings style tiles in the canvas palette, after the "Quick Settings tile and widget" frame. Three sizes picked by the launcher as it's resized: small (Home, Play/Pause, Volume down/up keys), medium (Power, Play/Pause, Volume down/up tiles), full (adds Mute, Home and the first four Apps-tab shortcuts with logos). Header: TV name, status lamp, app on the TV. A press connects if needed, sends the key, and the link drops 30 s later unless the app is open; it gives up after 8 s with a toast. If the TV wants a new pairing code, the widget cancels the pairing (nobody is there to type it) and says to open the app.
- Code: `phone/.../widget/RemoteWidget.kt` (draws), `WidgetActionReceiver.kt` (presses, not exported), `TvController.whenReady`, layouts `res/layout/widget_remote_{small,medium,full}.xml`, `res/xml/widget_remote_info.xml`. `RemoteApp` redraws the widget when the TV, connection, app on TV, power or shortcuts change.
- Uses the system sans font, not Schibsted Grotesk: not sure every launcher loads app fonts in widgets.
- Not checked: how it looks on the SCG22's launcher, whether the size breakpoints suit its grid, Power on the Chromecast from standby.

**TV browser.**
- **TV player.** The tab notes HLS (.m3u8), DASH (.mpd), plain video files and .vtt/.srt subtitles the page fetches (`protocol/.../Media.kt`). When one is found, a "TV player" pill appears on the TV toolbar and a "Video found on this page" row on the phone. It plays in Media3 ExoPlayer over the browser (`tv/.../NativePlayer.kt`) with the browser's User-Agent, the Referer the page sent, and cookies only if the stream is on the page's own site. The phone's existing video sheet drives it (play/pause, seek, ±10 s, speed, mute, "Back to the page"), plus subtitle timing ±0.5 s when subtitles were found. Subtitles are parsed and drawn by the app (`Subtitles.kt`), English picked if a file name says so. The TV remote works too: left/right skip 10 s, OK shows Media3's controls (speed, audio track), Back closes. Quality is chosen automatically by ExoPlayer; there's no manual quality picker. DRM streams fail and close with a message. Not tested on any real stream yet.
- **Ad lists.** HaGeZi Light (ads, trackers) and Pop-Up Ads, downloaded by the TV once a week from GitHub (`tv/.../AdLists.kt`), kept as 64-bit hashes (`HostBlocklist` in `Urls.kt`). Real lists checked on the Mac: 141,960 domains, 1.1 MB, 0.46 s to parse; none of 23 common sites (YouTube and its video hosts, Netflix, Plex, Tubi, Jellyfin, Google, GitHub…) blocked. The bundled seed list stays in use until the first download. HaGeZi's lists are GPL-3.0; the app downloads them, doesn't ship them.
- **Per-site ads switch.** The ads pill on the TV toolbar ("N ads blocked" / "Ads allowed here") toggles blocking for the site and reloads; the phone menu has "Allow / Block ads on this site". Stored on the TV.
- **Per-site zoom.** Phone menu: Zoom in / out / Reset (50–200 % in steps). CSS zoom set by a document-start script per site (`SiteScripts.kt`), so it sticks for that site's later pages. The TV toolbar shows a "%" pill when not 100 %; clicking it resets.
- **Split view.** Phone menu "Split screen (two tabs)": current tab left, next tab (or a new start page) right. The active pane has a yellow edge; clicking the other pane makes it active first. Typing, Back and the address bar act on the active pane only.
- **Site helpers.** `tv/src/main/assets/site-helpers.json`: press reject on OneTrust, Cookiebot, Didomi, CookieYes, Complianz, Osano, iubenda banners and Google/YouTube consent pages (first 30 s of a page only); press YouTube's "Skip ad", Netflix "Skip intro/recap", Prime Video and Disney+ skip buttons. Each button at most once per 10 s. Selectors are guesses from public markup; none checked on the live sites. Phone menu "Turn off/on site helpers". Logic checked in Node against a fake page.
- Already existed before this round: registers as the TV's browser for links, blocks popups without a click, closes popups that go to ad hosts.
- Not done: the Firefox engine (GeckoView) for extensions; decided against for size and RAM.
- TV debug APK: 2.3 MB → 5.6 MB, almost all Media3 (with Guava).
- Security notes: `security-reports/browser-player-adlists-widget-preflight.md`.

## Phone UX revamp (built 11/12, installed on the SCG22, not seen running)

Implements the "(revamp)" frames on the Doop canvas (placed above each original). Build, 32 phone unit tests and lint (0 errors) pass; installed on the SCG22 with adb. The device tool still refuses the phone ("Android Emulator is missing"), so no screen was looked at or tapped.

- **Remote tab:** header TV name with a chevron opens the TV list; status "Connected · YouTube on screen" (no volume number, ever); Power is its own round key in the header, TV settings moved into the ⋮ menu (menu now has icons and groups: TV settings / Switch TV, Pair again / Forget). Quick-launch row: the app on the TV (outlined, "On now") or the first shortcut, as many shortcuts as fit, then All apps (goes to the Apps tab). Compact D-pad/Touchpad switch. Pad (276dp, shrinks on narrow phones) beside a vertical volume rocker (`VolumeRocker` in `Kit.kt`). Back (wide, labelled), Home and a voice key under the pad; media keys below.
- **Not connected:** a problem card ("Can't reach Living Room TV" + the reason) with Retry now / Pair again and Choose a TV; the quick-launch row and mode switch are hidden, the keys stay greyed. The unreachable message now reads "Nothing answered at <ip>. Is the TV on, and on the same Wi-Fi as this phone?".
- **Type tab:** mic inside the field, Recent searches (chips, saved when Search is pressed, up to 8, "Clear" removes them; stored in the `tv_remote` prefs as `recent_texts`), and a "Pick a result on the TV" row: arrows plus a yellow Search (Enter). The Voice type and Delete pills are gone (the keyboard has backspace).
- **Apps tab:** "On TV now" card with a Type button, shortcuts three across, Edit/Done in the header shows remove badges (long-press still removes), "Add an app" is a grid tile.
- **Choose your TV:** "Paired"/"New" tag per TV (from `Prefs.hasConnected`), "Looking for TVs · N found", a "TV not in the list?" checklist, and the IP field pre-filled with the phone's own network prefix (e.g. "192.168.1."); Connect stays off until a full address is typed.
- **Browser:** tab count box in the header (tap = next tab); Click moved into the key row so the trackpad is taller. Video sheet: one horizontal volume rocker, speed key with an icon, "Note at 14:08" instead of "Quick note" when the time is known.
- Not built from the revamp designs: Macros (not a feature yet), the widget changes (the widget never showed volume; its layouts belong to the 11/12 widget work), the blocked-ads count in the phone's address bar (the TV doesn't send a count), and "search box is active" in the Type header (the protocol doesn't say reliably).
- Backup of `phone/src` before this round: session scratchpad `phone-src-backup` (there is no git repo).

## Design (Doop canvas, 11/9; implemented 11/10)

- Canvas: https://doop.design/c/Hr1SH3K17z. Palette, type and icon rules are in its `design-brief` style guide.
- Pages: "Phone remote (built)" 11 screens, "Phone (planned)" 3 screens, "TV app (planned)" 9 screens.
- Implemented 11/10 (screens for features that exist):
  - Phone: Choose your TV, Pair (full-screen hex keypad, wrong-code state), Remote with D-pad / Touchpad / not-connected banner, menu, Type on TV, Apps grid with real logos and "On TV now", Add an app sheet, Browser trackpad (with the same keypad for the browser PIN). Remote / Type / Apps bottom tabs.
  - TV: the "TV: Browser" tab strip and toolbar (back, reload, address, Reader, ads-blocked count, phone cursor / PIN, bookmark). Toolbar items take the yellow focus ring when the pointer is over them and are clicked with it.
  - New because the designs show them: Reader mode (phone key and toolbar pill), bookmarks saved to the start page, per-page blocked-ad count.
  - Assets: Schibsted Grotesk and DM Mono bundled (OFL), Lucide icons converted from the canvas sprite to vector drawables (ISC), app logos from the canvas. Licences in each app's `assets/licenses/`.
- Deviations: the trackpad screen keeps Forward, Start page, tabs, desktop/mobile sites and pointer speed in its ⋮ menu (not in the design, but they existed); "Browser on TV" was added to the remote menu as the way in; the share sheet is the system one.
- Not implemented (planned pages, new features): Macros, Quick Settings tile and widget, TV Home, Find an app, Install apps, Storage, Health and network, Media, Search and watchlist, Dashboard screensaver. Decided 11/10 to leave these for a separate plan.
- Checked on the SCG22 phone: each built screen compared against its frame; 24/24 browser checks and 9/9 new-feature checks (Reader, ad count 5/5 loads, bookmarks, pointer clicks on the toolbar) pass. Pairing with a real TV and "On TV now" were not checked (no TV on hand).
- Known limit: the TV toolbar is sized for a 960dp-wide TV; on a narrow portrait screen the PIN pill crowds out the address field.

## TLS on the browser link (built and tested 11/15)

- Why: the browser link (TCP 8765) was plain text, so typed passwords and URLs were readable by anyone on the same Wi-Fi. Findings 13 and 14 in the preflight.
- What changed: `protocol/.../Tls.kt` (`PinnedTrust`, fingerprint helper), `Auth.kt` (proofs now cover role, nonce and the certificate fingerprint), `ControlServer.kt` (TLS 1.2/1.3 only, no plaintext mode; `OK <name> <tvproof>`), `ControlClient.kt` (pins the certificate, verifies the TV's proof, new failures `IdentityChanged`, `SecureFailed`, `Untrusted`). TV: `TvIdentity.kt` makes an EC key plus self-signed certificate in the Android Keystore. Phone: `BrowserLink`/`Prefs` remember the fingerprint per TV after the first successful pairing; `BrowserScreen` shows a warning if it changes.
- Decisions: no plaintext fallback (a downgrade path would defeat the point), so an old TV app and a new phone app can't talk; the phone says to update the TV app. A failed TLS handshake does not count towards the PIN lockout. The TV never sends a PIN-derived value before the phone has proved itself, so asking the TV for one is not an offline-guessing route.
- Bug found only on the real Chromecast: the Keystore key rejected every handshake (`INCOMPATIBLE_DIGEST`) because Android's TLS stack signs with the raw "no digest" mode. Fixed by allowing `DIGEST_NONE` on the key. JVM tests could not show this because they don't use the Keystore.
- Tests: `protocol` 48 and `phone` 33 pass; 7 new link tests (nothing in clear text, plaintext client gets no challenge, failed handshakes don't lock, pinned reconnect, different certificate refused before any PIN is sent, TV that can't prove the PIN rejected, plaintext TV refused by the phone). Lint: 0 errors in both apps.
- Checked on the real Chromecast (Android 14), from the Mac over Wi-Fi: TLS 1.3, same certificate on every connection, correct PIN accepted with the TV's proof verified, wrong PIN refused, proof made for another certificate refused, plaintext client gets nothing. The app's own Kotlin client was also run against it (first pairing, pinned reconnect, wrong certificate gives `IdentityChanged`, wrong PIN gives `WrongPin`).
- Not checked: the phone app's screens for this (the PIN screen with the identity-changed warning, the "update the TV app" message). Both apps were installed on the SCG22 and the Chromecast, but the phone UI was not driven.
- Remaining weakness at this point: the first pairing trusted whatever certificate the TV showed, and a device intercepting it could brute-force the 6-digit PIN from the proof. Fixed the same day, see next section.

## Pairing codes instead of a PIN (built and tested 11/15)

- Why: any proof built from a 6-digit PIN can be brute-forced offline in milliseconds by whoever receives it, so a device in the middle of the first connection could learn the PIN. A full PAKE (SPAKE2) needs elliptic-curve maths the TV app doesn't have without a big dependency.
- What: Bluetooth LE Secure Connections passkey entry. The TV shows a fresh 6-digit code per attempt; phone and TV check its 20 bits one at a time (phone commits, TV commits, phone opens, TV opens), each commitment an HMAC keyed by a random nonce over role, round, the certificate fingerprint that side sees, and the bit. A side without the code is caught at its first wrong guess having learnt one bit, and the next attempt has a new code. Success then hands the phone a random 256-bit key (`PAIRED <name> <id> <key>`); reconnections prove that key both ways (`AUTH <id> <hmac>`), bound to the certificate. The phone stores id, key and fingerprint (`Credential`).
- Code: `protocol/.../Auth.kt` (`Credential`, `PairedPhones`, `Auth`, `Passkey`), `ControlServer.pair()`, `ControlClient.pair()`, new failures `NotPaired`, `Busy`. TV: `PhoneStore.kt` replaces `PinStore.kt` (up to 8 phones, oldest dropped; removes the old PIN); the status pill shows "Pairing code 123456" while a phone pairs, plus a toast. Phone: `Prefs.browserCredential`, `BrowserLink` connects first and asks for the code when the TV shows it; a wrong code starts a new attempt automatically (the TV shows the next code); an identity change pairs again with a notice.
- Decisions: one pairing at a time (`ERR busy`), so nothing can swap the code on screen mid-attempt; abandoned or timed-out attempts count towards the lockout; a pairing that times out on the phone isn't retried unasked for the same reason.
- Tests: `protocol` 55 (25 link tests). New: pairing with the code on screen, reconnect with key and no code, wrong and non-numeric codes, fresh code per attempt, lockout, one pairing at a time, abandoned attempt clears the code, unknown key, a relay in the middle with its own certificate forwarding every byte while the person types the right code (fails, TV issues no key), an impostor TV without the code (phone reports `Untrusted`), plus primitive tests. Checked the relay test is real: with the fingerprint removed from the commitments it fails (the relay pairs). `phone` 33 pass and lint 0 errors, checked on a copy of the tree because the working tree also holds unfinished video-volume work (`prefs.videoVolume` missing) that doesn't compile yet.
- Checked on the real Chromecast from the Mac (Python client, code read from the TV screen with uiautomator): pairing succeeded, key reconnect with the TV's proof verified, wrong key refused, wrong code refused at bit 0, code removed from the screen afterwards. One test pairing from the Mac is now in the TV's list; its key existed only in that script.
- Not checked: the phone app's own pairing screens on a device (the phone build in the working tree doesn't compile until the video-volume change is finished, so the new phone APK was not installed).
- Still open: no on-TV way to remove paired phones except clearing the app's storage.

## Stronger ad blocking (built 11/23, partly checked on the SCG22)

- **Levels.** Off, Basic (bundled seed list), Standard (default: EasyList, EasyPrivacy, uBlock Origin's filters with its `!#include` files, badware, privacy, quick fixes, unbreak, HaGeZi Pop-Up Ads), Strict (adds HaGeZi Light, which broke some video players before). The TV downloads the lists weekly (about 8 MB) into `files/adlists/`, one file each; a failed list keeps its last copy. The old single "stronger lists" toggle (off by default) is gone; everyone is on Standard.
- **Engine.** `protocol/.../AdFilter.kt`, pure Kotlin, own code. Reads the common Adblock Plus / uBlock Origin syntax: `||host^`, anchors, `*`, `^`, regex (only with `domain=`), `@@`, party, types, `domain=`, `important`, `badfilter`, `popup`, page exceptions (`document`, `elemhide`, `generichide`, `specifichide`), `!#if`. Unknown options drop the rule. Plain host rules are 64-bit hashes; the rest are indexed by a word of the pattern. Request types are guessed from the Accept header, the extension and a Range header.
- **Checked against Ghostery's engine** (MPL-2.0, run in the session scratchpad, not shipped) on the same lists and a corpus of 2,459 requests crawled from 30 sites plus known ad and video hosts: identical verdicts on all 2,457 comparable ones. Ad scripts, ad frames, trackers and YouTube's ad stats blocked; YouTube player and googlevideo, Tubi, Vimeo, Pluto, JW Player, Plex, Jellyfin, Netflix, Twitch not blocked. Re-run: `ADLISTS_DIR=<lists> ADLISTS_CORPUS=<tsv> ./gradlew :protocol:jvmTest --tests '*AdFilterListsCheck*' -i`.
- **Element hiding.** `tv/src/main/assets/adblock/cosmetic.js` in every frame asks the TV (listener `tvAdblock`) for the site's CSS plus the complex generic selectors, then sends the class names and ids it sees and gets the matching generic rules back (uBlock Origin's approach; 95 % of generic selectors are plain classes or ids). CSS goes into a constructed style sheet, which page CSP doesn't block.
- **Scriptlets.** `tv/src/main/assets/adblock/scriptlets.js`, own code for 17 scriptlets (set-constant, abort-on-property-read/write, abort-current-script, prevent-addEventListener, no-setTimeout/setInterval-if, no-window-open-if, no-fetch-if, no-xhr-if, remove-attr, remove-class, json-prune, noeval, the two nano boosters, set-local-storage-item). `trusted-*` and unknown scriptlets are ignored. WebView only gives a page the document-start scripts registered well before it starts (registering at navigation start, even on the main thread, was too late on the SCG22), so all rules are registered ahead of time in 32 groups, each limited to its sites' origins (about 20,000 origin rules, built once per filter in about 300 ms off the main thread). Sites named only as `name.*` get no scriptlets.
- **Service workers.** Their requests now go through the filter too (rules that need the page are skipped; nothing is blocked while the site on screen has ads allowed).
- **Phone.** Browser tab ⋮ ▸ "Ad blocking…" opens a sheet: level, Hide ad spaces, Anti-adblock fixes, Site helpers, this site's allow/block, the allowed-sites list with Remove, and "Update now" with the list date. The TV keeps the settings and sends an `ADBLOCK` line on connect and after changes; the phone sends `AL`, `AO`, `AS`, `AU`. An older TV app sends no `ADBLOCK` line, so the phone shows the old menu items; an older phone's "Stronger ad blocking" switches between Basic and Standard.
- **`siteOf`** now keeps country domains apart ("bbc.co.uk", not "co.uk"), for third-party checks and per-site settings. Zoom or allow entries stored under "co.uk" and similar stop matching.
- **Checked on the SCG22** (TV app on the phone, WebView 158): lists download and build (207,182 rules, 3.4 to 7.6 s in the background; app Java heap about 40 MB); on cnn.com gpt.js is blocked, Google's ad library never starts, no ad frames, 811 hiding rules in place; CNN's and Dailymotion's scriptlets work once registered. Not checked on a device: the final ahead-of-time scriptlet registration and the phone sheet.
- **On the Chromecast (11/23).** Paired again over wireless debugging (the Mac's key was no longer trusted; port changes, address 192.168.0.176). Filter build time: debug APK 46 s, then 23 s after replacing regular expressions in the parser with plain checks (regexes are very slow on Android); release APK 4.3 s, 2.8 s after `adb shell cmd package compile -m speed -f app.tvremote.tv`. Debuggable builds run this code several times slower, so **install the release build on the Chromecast**: `./gradlew :tv:assembleRelease`, then zipalign and sign `tv-release-unsigned.apk` (there's no release signing config yet; 11/23 it was signed with the debug key, so debug installs can still replace it). Building the scriptlet groups takes another 0.5 s. Heap about 35 MB.

## iOS first build (12/8)

- **What.** An iPhone app ("TV Remote", `iosApp/`) showing only the D-pad, copied from the Android design into `shared/` with Compose Multiplatform 1.13.0. The keys press, buzz and repeat but send nothing. `Wire.kt` and `Watch.kt` moved to `protocol/src/commonMain`, so they build for Android, TV and iOS; the rest of `protocol` is `jvmMain`. Kotlin went from 2.1.20 to 2.5.0; Gradle and AGP did not change.
- **Haptics.** iOS ignores the haptic type the Android keys use (`TextHandleMove`); the iOS keys use `VirtualKey`.
- **Commands.** `protocol` tests are now `./gradlew :protocol:jvmTest`. The ad list check is `ADLISTS_DIR=<lists> ADLISTS_CORPUS=<tsv> ./gradlew :protocol:jvmTest --tests '*AdFilterListsCheck*' -i`.
- **Clock text.** Watch-note times now always use the digits 0-9, not the phone locale's digits.
- **Signing.** Team ID and JDK path are in the git-ignored `iosApp/Config/Local.xcconfig`; the Xcode project and `Info.plist` come from `xcodegen generate`.
- **Checked.** Installed and launched on the iPhone 16 (iOS 27.2.1); the process stayed up and a screenshot of the phone showed the D-pad as designed. The shared tests passed on the JVM and, from a throwaway copy, on Kotlin/Native for macOS, not on iOS. Not checked: haptics, hold-to-repeat and feel by hand, VoiceOver.
- **Later.** AGP warns that the `kotlin.android` plugin is deprecated from AGP 9.

## iPhone remote control (12/8)

- **What.** The iPhone app now finds the TV with Bonjour, pairs with the code the TV shows, and sends D-pad/OK, Back, Home, volume up/down/mute and Power. It reconnects on launch and on return to the foreground, drops the link as soon as it goes to the background, and shows a card for each failure (unreachable, timeout, wrong code, code refused, pairing interrupted, certificate changed, Local Network off).
- **Where.** The Android TV Remote v2 protocol is in a new common Kotlin module, `atv/` (protobuf, framing, pairing, remote session, controller, certificate builder). Android still uses its own copy in `phone/`; it can move to `atv` later. Swift does only what Kotlin can't: `Keychain.swift` (RSA key, signing, identity), `TlsConnector.swift` (Network.framework TLS with the client certificate), `Bonjour.swift`.
- **Certificate.** `atv` writes the X.509 certificate by hand (DER), same shape as the Android Bouncy Castle one; the Keychain key signs it. The JDK parses and verifies it (`CertificateJcaTest`), and the TV accepted it from the Mac and the iPhone.
- **TV keeps one client per name.** The TV drops a paired client when a new one pairs with the same certificate name (it logged "Deleting entry for atvremote-… (CN=atvremote)"). The Android app still uses CN=atvremote; the iPhone now uses `atvremote-` plus the first 12 hex characters of SHA-256 of its public key (`ClientCertificate.commonName`), so the two no longer unpair each other. The iPhone rebuilt its certificate once for this (Keychain label `.v2`) and had to pair again. Giving Android a per-install name is left for the stage where Android moves to `atv`; each Android install would pair once more then.
- **Review fixes (12/8).** The pin is now taken from the certificate the pairing code checked (the TV shows the same certificate on ports 6466 and 6467, checked with `openssl s_client`). Backoff starts over after a connection that reached Ready. A pairing step that times out says "The TV stopped responding." A stale Bonjour lookup timer no longer cancels a newer lookup. The address field uses the state-based text field.
- **Commands.** `./gradlew :atv:jvmTest :atv:macosArm64Test`. Live check from the Mac: `ATV_HOST=<tv ip> ATV_STATE_DIR=<dir> ATV_CODE_FILE=<file> ./gradlew :atv:jvmTest --tests '*LiveTvCheck*' --rerun -i` (put the TV's code in the file when asked).
- **Checked.** 37 JVM and 34 macOS tests pass; phone unit tests pass. On the iPhone 16 the user checked all ten by-hand steps: Local Network prompt, Bedroom TV in the list, pairing, every key with Power off/on, relaunch, background over a minute, Wi-Fi off/on with Retry, Local Network off card, typed address, forget and pair again. Key presses were also seen in the TV's input events. Not checked: VoiceOver reading, Keychain items after deleting the app, the "TV not in the list" tips only after 10 s (they always show, as on Android).

## iPhone browser tab (12/8)

- The iPhone app has a bottom bar, Remote | Browser, like the Android app. The Browser tab pairs with the TV browser app over the existing TLS link on port 8765 and drives it: trackpad, scroll strip, address bar, live keyboard, the ⋮ menu (tabs, split, zoom, desktop sites, pointer speed), the "Blocked … · Allow once" notice, and a Video page (now playing, scrubber with "Ends at", ±10 s, play/pause, video volume, speeds, full screen). The TV app did not change.
- Shared code: `Auth.kt` (key proofs and code pairing) moved to `protocol/commonMain`, with HMAC and secure random from the platform (`Crypto.jvm.kt`, `Crypto.apple.kt`). The trackpad tracker, scroll strip and clock helpers moved from the Android phone app to `protocol/commonMain` too. The client is `atv/.../browser/BrowserClient.kt`, the same lines as the Android `ControlClient`; `BrowserLink.kt` carries the Android retry rules. The iPhone UI is `shared/.../BrowserScreen.kt`, `VideoPanel.kt`, `TrackpadPad.kt`.
- Security: the browser link sends no client certificate (a second `TlsConnector` with no identity). The TV's certificate is pinned and checked before anything is written. The credential (id, key, fingerprint) is a Keychain generic password (service `app.tvremote.browser`, this device only), never in UserDefaults. "Forget this TV" deletes it. Pointer speed is in UserDefaults.
- Tests: protocol 107 on the JVM (1 skipped) and 29 on macOS, with fixed HMAC/proof vectors recorded before the move; ControlLinkTest unchanged (25). atv 95 on the JVM (2 live checks skipped; 17 of them against the real TV-side `ControlServer`: pairing, wrong and non-digit codes, unknown key, busy, lock, relay, impostor TV, a TV without the key, changed certificate with nothing written, plaintext server, refused port, oversized line, move batching, STATE/VIDEO/ADBLOCK, pings against a 3 s idle timeout) and 73 on macOS. `BrowserLiveCheck` (env-gated) paired a Mac with the Chromecast's browser, reconnected with the key and moved the pointer.
- **Differences from Android.** A closed port is its own failure ("The browser isn't running on the TV"); the remote treats it like unreachable. The retry rules live in the shared link code, not the screen. A drop during a working link is retried. Leaving the Browser tab while it waits for a code resets it to idle (Android keeps waiting). The Keychain item is named `browser.<TV address>`. The remote's pairing screen shows a spinner while it asks the TV for a code. The Video page has no Quick note button (notes are a later stage). The keyboard goes away when the keyboard key is tapped again or the pad or strip is touched. Typed text is split so each line also fits the TV's 4096-byte limit after encoding, and long non-Latin addresses are trimmed to fit. A failed Keychain write keeps the link working, and the next connection asks for a code again.
- Checked by hand on the iPhone 16 against the Bedroom TV: first pairing and a wrong code, relaunch without a code, trackpad, strip, address bar URL and search, live typing with backspace and Enter, the menu, pointer speed kept after relaunch, the blocked notice, closing the TV browser and "Open the browser on the TV", background for over a minute, Wi-Fi off and on with Try again, keyboard dismiss, the Video page with a full-screen video, and the Android phone's Browser tab afterwards.
- Not checked: the "TV identity changed" warning by hand (it needs the TV browser's data cleared; covered by tests). Not built (next stage): ad-blocking sheet, quick note and Notes tab, the phone's hardware volume buttons on the Video page.

## All devices home (Phase 1 of the universal remote, 12/9)

- **Goal.** The app becomes a universal remote for the TV, the Midea AC (NetHome Plus) and the HP Ink Tank Wireless 410 printer. It opens on "All devices"; the existing TV flow (picker, pair, Remote | Browser) sits under the TV row. Shared screens for iPhone and Android are on the Doop canvas page "All devices (shared iPhone + Android)", screens 1 to 13.
- **Phase 1 (this change).** Both apps open on All devices. The TV row shows the paired TV with its live status, or a dashed "set up" row. The remote header has a back arrow to All devices; on Android, Back on the Remote tab does the same. The TV picker's Back goes to All devices when no TV is chosen yet. The AC and printer rows say "Coming soon" and do nothing. The TV link stays connected while All devices is showing.
- **Code.** iOS: `shared/.../DeviceHome.kt`, `App.kt` (`Device`, `toDevices`), `RemoteScreen.kt` (`onDevices`), `Icons.kt` (`AirVent`, `Printer`). Android: `phone/.../ui/DeviceHome.kt`, `AppRoot.kt`, `RemoteScreen.kt`, `res/drawable/ic_air_vent.xml`, `ic_printer.xml`.
- **Not yet.** Listing the last-used device first waits until a second device works. The plan's next phases: Midea LAN core in a new `lan/` module, AC screens (key pasted from msmart-ng), printer status and queue, then share-to-print with preview and options.
- **Printer facts (12/9).** Accepts JPEG, PWG raster, URF, PCLm and HP PCL, not PDF, so PDFs are turned into page images. One-sided only. Colour modes: color, monochrome, process-monochrome. Quality: draft, normal, high. Ink levels come back as -2 (unknown): ink-tank printers don't measure ink.
- **AC.** Midea, hardware address 70:86:CE:BA:A3:CA, named "Master Bedroom" on the NetHome Plus account. Answers msmart-ng discovery as V3 (type 0xAC, port 6444), so it needs a token and key. On 12/9 the NetHome Plus cloud returned 9999 "system error" for the key with a valid login that owns this AC; the MSmartHome cloud refused the login. Phase 2 is built and tested against a pretend AC until a key is available.
- **Checked (12/9).** Android on the Samsung SCG22: All devices, open the TV, back by the header arrow and by the system Back gesture; each device row reads once to the screen reader. iPhone 16: installed and launched (the later one-label fix is not yet installed there).

## Midea AC over the LAN (Phase 2 of the universal remote, 12/9)

- **What.** New module `lan/` (Kotlin Multiplatform: jvm for Android, iOS, macOS for tests) that talks to the Midea AC directly on the Wi-Fi. No screens yet; Phase 3 adds them to both apps.
- **Pieces.** `AcFrames.kt`: the AC's query, set and state frames, and `AcState`. `MideaPackets.kt`: V2 packets (AES-128-ECB, MD5 signature), V3 framing and the token/key handshake (AES-256-CBC, SHA-256), and reading discovery answers (`AcDiscovery`). `AcLink.kt`: `state()` and `apply(state)` over one kept-open connection, retrying three times on silence and reconnecting after any failure or after 11 hours (the AC drops session keys at about 12). `Crypto.kt`: AES, MD5 and SHA-256 per platform (javax.crypto on jvm, CommonCrypto on Apple). `JvmLanConnector.kt`: TCP for Android. iOS gets its socket in Phase 3, next to `IosTransport`.
- **Setting the state.** `apply` sends every field back, so features the app has no control for yet (purifier, follow-me, freeze protection) keep what the AC reported. The beep is off by default.
- **Tests.** `WireTest` checks frames, packets, the handshake and discovery byte for byte against msmart-ng 2026.11.1 output. `AcLinkTest` runs the client against `FakeAc`, a pretend V3 AC with its own encoder: state, apply, one connection, wrong key, wrong token, silence, split packets, unrequested messages, unreachable, session renewal. Both run on jvm and on macOS (CommonCrypto).
- **Real AC (12/9).** `AC_HOST=192.168.0.109 ./gradlew :lan:jvmTest --tests '*AcLiveCheck*'` read its discovery answer: V3, port 6444, name `net_ac_A3CA`. Reading its state needs the token and key (`AC_ID`, `AC_TOKEN_FILE`, `AC_KEY_FILE`).
- **Getting the token and key (12/11).** NetHome Plus no longer hands them out: `getToken` returns 9999 for every account, the msmart-ng shared ones included (Midea retired that service around August 2026, see mill1000/midea-msmart#290). What worked: move the AC to the MSmartHome app, sign in there with an email password (a Google sign-in account needs one set in the app), and fetch with `midea-local` 15.5 (`SmartHomeCloud`, which finds the account's regional server; msmart-ng's MSmartHome login said "wrong password" for the same account). Its "method 1" pair (little-endian udpid) is the one the AC accepts. With it the live check read the real state: on, dry mode, 28 °C, indoor 27.6, outdoor 29. Python from python.org needs `SSL_CERT_FILE` set to certifi's bundle for `aiohttp`.
- **Where the key lives.** `.secrets/midea-ac/` in the main checkout (token, key, and `ac.env` with all four variables), owner-only, ignored through `.git/info/exclude` (not `.gitignore`, so it's never committed). Run the checks with `set -a; . "<checkout>/.secrets/midea-ac/ac.env"; set +a`.
- **Control check (12/11).** `AC_CHANGE=1` adds `changesTheTargetAndRestoresIt`: target 28 → 27, read back 27, restored to 28 with mode and power unchanged. Passed on the real AC.

## AC screens (Phase 3 of the universal remote, 12/11)

- **Flow.** The AC row on All devices opens: Find it (sweeps the /24 every 3 s; an IP field for when it doesn't show), Paste its key (token and key, checked for length and hex before Connect; saved only if the AC answers with them), then the controls: set temperature with − / +, room temperature, Mode, Fan speed, Swing, and Turn on / off. Problems show as cards: can't reach it (Try again, Find it again) and key refused (Paste a new key). The menu has Find it again, Paste a new key and Forget this AC.
- **Shared logic in `lan/`.** `AcController` holds the saved setup, polls every 15 s while the AC screen or All devices is showing (stops in the background), sends changes at once and shows them before the AC confirms. `AcChoices` maps the AC's values to the on-screen choices (fan 101/102 is Auto). `findAcs` and `LanUdp` do discovery by unicast to every address on the subnet, so iOS needs no multicast entitlement. Sockets: `JvmLanUdp` for Android, `PosixLan.kt` (BSD sockets) for iPhone.
- **Where the key is kept.** iPhone: Keychain item `midea.ac`. Android: private prefs, sealed with AES-GCM under an Android Keystore key (`KeystoreAcStore`); app backup is already off.
- **Tests.** `AcControllerTest` (13, jvm and macOS) runs the controller against `FakeAc`. `PosixLiveCheck` (macOS, env-gated) ran the iPhone socket code on the Mac: the sweep found 192.168.0.109 and read its state. `AcLiveCheck.sweepFindsTheAc` does the same on jvm.
- **Checked (12/11).** iPhone 16: built, installed and launched; the screens themselves not yet looked at. Android: builds; not installed (no phone attached).

## Printer status and queue (Phase 4 of the universal remote, 12/11)

- **What.** The printer row on All devices opens: Find it (sweeps the Wi-Fi for anything answering IPP on port 631, every 3 s; an IP field when it doesn't show), then the printer: model, name and address, any problem the printer reports ("Out of paper", "Ink is low", "Paper jam", cover open) as a card, a note that this printer doesn't report ink levels, and the print queue with a Cancel button per job. Menu: Find it again, Forget this printer. Printing from the phone is Phase 5.
- **Code, shared (`lan/`).** `Ipp.kt` writes and reads IPP 1.1 messages. `PrinterLink.kt` sends them as one-shot HTTP POSTs to `/ipp/print` (Content-Length and chunked replies both handled): `status()`, `jobs()` (not-completed, oldest first), `cancel(id)`. `PrinterController.kt` keeps the saved printer (`PrinterStore`), polls every 4 s while the screen shows and the app is in front, keeps trying after a failure (printers sleep), sweeps with `scan()` (32 addresses at a time, short connect timeout), and `findAgain()` follows the printer by name to a new address. `PrinterChoices.kt` turns the printer's reason keywords and job states into plain words. `LanUdp.hosts()` (new, default empty) gives the sweep its addresses on both platforms.
- **Code, screens.** iPhone: `shared/.../PrinterScreens.kt`, `DeviceHome.kt`, `App.kt`, `MainViewController.kt`; the chosen printer is kept in app settings (`DefaultsPrinterStore`). Android: `phone/.../ui/PrinterScreens.kt`, `DeviceHome.kt`, `AppRoot.kt`, `RemoteApp.kt`, `MainActivity.kt`; kept in `PrefsPrinterStore`. The AC screens' header, tips and text field are now shared between the two flows.
- **Tests.** `PrinterTest` (15, jvm and macOS) runs the link and controller against `FakePrinter`, an IPP printer with a queue: status, chunked answers, queue order, cancel and refused cancel, unreachable, non-IPP answer, plain-word problems, polling only while shown, recovery after sleep, cancel refreshing the queue, sweep, save only when it answers, find again at a new address, forget.
- **Real printer (12/11).** `PRINTER_HOST=192.168.0.113 ./gradlew :lan:jvmTest --tests '*PrinterLiveCheck*' -i` (read-only) read: HPB3747F, HP Ink Tank Wireless 410 series, idle, accepting jobs, no problems, empty queue, and the sweep found it. Cancel was only tested against the pretend printer: there was nothing in the queue to cancel.
- **Cancel on the real printer (12/11).** The HP only lets a job's own user cancel it: a Cancel-Job request with no `requesting-user-name`, or the wrong one, gets 0x403 forbidden. The app now sends the job's `job-originating-user-name` (so jobs from the Mac cancel too), and every request carries a user name. Names and users come back as language-tagged strings (tags 0x35/0x36, e.g. `en-us` + text) and are decoded; before, every job showed as "Document". Found with empty jobs from Create-Job (no paper used). The printer keeps a cancelled job listed as "Printing" for a while, so the app keeps "Cancelling…" (spinner, no Cancel button) on the row until the job leaves the queue, polls every 1.5 s meanwhile, and gives up the label after 30 s. A refused cancel for a job that is already gone counts as done.
- **Checked.** iPhone 16: installed and used on the real printer: the list, job names and Cancel work; the "Cancelling…" fix is installed, not yet looked at. Android: builds, not installed (no phone attached). Out-of-paper shows as a card when the printer reports `media-empty` (as it did on 12/11).

## Printing from the phone (Phase 5 of the universal remote, 12/11; iPhone and Android)

- **Why the app must draw the pages.** Asked directly (Validate-Job, which prints nothing), the HP Ink Tank 410 refuses `application/pdf` (0x040a) and accepts `image/jpeg`, `image/urf`, `image/pwg-raster`, `application/PCLm`, `application/vnd.hp-PCL` and `application/octet-stream`. Macs and phones print PDFs to it because the operating system turns the PDF into raster pictures first (AirPrint). So does the app: each page is drawn to a JPEG the size of the sheet at 300 dpi (A4 2480x3508, Letter 2550x3300, 4x6 photo 1200x1800), whole, centred, turned a quarter when that fits larger; the printer is sent those.
- **The job.** `PrinterLink.print`: Create-Job (name, copies, `print-color-mode` color/monochrome, `print-quality` 3/4/5, `media`, `print-scaling=fit`), then one Send-Document per page with `last-document` on the final one, so the queue shows one job. A printer that refuses Create-Job gets one Print-Job per page ("name (2 of 5)"). If a page fails midway the started job is cancelled. Pages are drawn one at a time as they're sent, so a long PDF doesn't sit in memory. Uploads get 60 s per page. The real printer accepted these exact settings on an empty job (no ignored attributes) and the job cancelled cleanly.
- **Code, shared (`lan/`).** `PrintOptions.kt` (`PrintOptions`: copies 1-99, colour, quality, paper; `PrintDocument`: what a phone opens a file as). `PrinterLink.print`, `PrinterController.print` (draws at the paper size, returns `Sent`, `Unreachable`, `Refused`, `BadDocument`, and re-reads the queue).
- **Code, iPhone.** `iosApp/Sources/Documents.swift` (PDFKit draws PDF pages, UIImage draws pictures, both onto a white sheet as JPEG; the file is copied to a temp folder first and removed on close), `IosPrintDocument.kt` (bridge; JPEG preview decoded with Skia), `PrintInbox.kt` (a file waits here until printed or dropped), `PrintScreen.kt` (preview with Previous/Next, copies, colour, quality, paper, Print with page progress, plain-words errors), `PrinterScreens.kt` (picks a printer first if none; then the print screen), `App.kt` (a shared file jumps to the printer; a file that won't open shows a message), `MainViewController.kt` (`RemoteApp.openDocument`), `TvRemoteApp.swift` (`onOpenURL`).
- **The share-sheet route (iPhone).** `project.yml` declares PDF and picture document types (`LSSupportsOpeningDocumentsInPlace: false`, rank Alternate), so TV Remote shows in the share sheet for PDFs and pictures ("Open in" / "Copy to"). A real Share Extension was not used: an extension can't open the main app on iOS and would need an App Group.
- **Tests.** `PrinterTest` is now 25 on jvm and macOS: one job with all pages and the right settings, the one-job-per-page fallback, cancel of a half-sent job, page sizes drawn, failure kinds, copies bounds. The iPhone drawing code (Swift) has no automated test.
- **Android.** `phone/.../data/PrintFiles.kt` (copies the shared file to the cache, then PdfRenderer for PDFs, one page at a time behind a Mutex, or BitmapFactory with EXIF orientation for pictures; same sheet sizes and quarter-turn rule as the iPhone), `PrintInbox.kt`, `ui/PrintScreen.kt`, `ui/PrinterScreens.kt`, `AppRoot.kt`, `MainActivity.kt` (handles `ACTION_SEND` in `onCreate` and `onNewIntent`; the handled URI is saved in the instance state so a restored activity doesn't reopen it), and `AndroidManifest.xml` (SEND filters for `application/pdf` and `image/*`). The page counter is centred from the start (equal-weight buttons).
- **Checked (Android, 12/11).** Samsung SCG22: a PDF shared in opens the print screen with a preview, Print sends it to the real printer and the job shows in the queue as "test.pdf". Tested with a file in the app's own storage; a `file://` URI into /sdcard/Download is refused by Android (MediaProvider), which shows the "Can't print that file" message as intended. Real shares use `content://` URIs with a read grant. Not yet tried from the Files app or Photos share sheet, with a multi-page PDF, or with a picture.
- **Not yet.** A "Print a file" button on the printer screen (file picker) for files that aren't shared in. Page ranges.

## AC display light, light theme and softer corners (12/11; iPhone and Android)

- **Display light.** The AC's front light is a toggle, not a setter: `AcFrames.toggleDisplay` sends the same frame msmart-ng's `ToggleDisplayCommand` does (a query frame, bytes `41 02 00 FF 02 00 02 ...`), and the state read back says whether it is on (byte 14, `0x70` is off). `AcLink.toggleDisplay` and `AcController.toggleDisplay` (shows the flip at once; the session loop sends it ahead of other changes and drops a stale poll). Both apps have a full-width "Display light" row under Eco, Turbo and Sleep.
- **Light theme.** `Tok.*` kept its names but now reads from a state-backed palette (dark or light "paper" version of the calculator look; the yellow key is the same in both, with dark text via `Tok.OnSignal`). Appearance is System (default), Light or Dark, set from an "Appearance" row on All devices and kept in the app's settings (key `appearance`). Android: `ui/Theme.kt`, `Prefs.appearance`, `MainActivity` (system bars), `values/` and `values-night/` window background. iPhone: `DPad.kt` (`Tok`, `Appearance`, `Radius`), `App.kt`, `DeviceHome.kt`, `MainViewController.kt` (sets the view controller's interface style for the status bar and keyboard); `UIUserInterfaceStyle: Dark` is gone from `project.yml`. Not changed: the TV-side apps, the web pages in the TV browser, the home-screen widget.
- **Corners.** Keys, chips and buttons went from fully round to about a third of their short side; panels are 12 to 18 dp. Circles stay for lamps, the switch, the slider thumb and number badges. Mocks: Doop canvas page "Light theme + AC display light".
- **Checked.** 69 jvm and 63 macOS `lan` tests, 95 `atv`, 107 `protocol`, 18 phone unit tests pass; `ProtocolTest.changedTvCertificateIsRefused` failed once earlier and passed on rerun (flaky, left alone). The golden frame matches msmart-ng's own output. Live on the real AC: the light flipped off and back on (`AcLiveCheck.flipsTheDisplayLightAndRestoresIt`, opt-in). Android (Samsung SCG22): installed and viewed in light and dark, display row toggled the real AC. iPhone 16: built, installed and launched, process stayed up; the screens were not looked at (no way to take a screenshot of the phone from here), so the iPhone light theme and Appearance picker are untested by eye.

## Next steps

- [x] Confirm phone platform (Android or iPhone). Android.
- [x] Prototype the browser and phone trackpad first. Done 11/10.
- [x] Widevine level on the Chromecast: L1 (11/10).
- [ ] Play a DRM stream in the TV browser (start page ▸ DRM test streams) and judge speed.
- [x] TV app installed on the Chromecast over wireless debugging (11/10).
- [ ] Pair the phone app with the Chromecast and judge the pointer feel; tune `BASE_GAIN`, `MAX_BOOST` in `TrackpadTracker.kt`.
- [x] TLS for the control channel and safe first pairing (done 11/15).
- [ ] A "Forget paired phones" option on the TV.
- [ ] Scope and build the first version.

## Conversation log

| Date | Topic | Outcome |
|------|-------|---------|
| 11/2 1:23 AM | Initial idea: app to enhance the Chromecast | Phone remote and TV utility ideas; suggested first version |
| 11/2 1:31 AM | Fixing weak browser and app shortage; more features | Browser and app-gap fixes, extra features, priority list |
| 11/2 1:52 AM | What a WebView is; test with a streaming link | WebView capabilities and limits; declined the pirate-site link, suggested legal test sites |
| 11/4 | Full feature research, five agents | Findings section above; full report given in chat |
| 11/4 | Build the phone remote | `phone/` app builds, 9 JVM tests pass; not run on a device yet |
| 11/9 | Screens in Doop | New "Chromecast App" canvas, 23 frames on 3 pages |
| 11/10 | Prototype browser and trackpad | `tv/` and `protocol/` modules, trackpad screen in `phone/`; 24/24 live checks on a phone |
| 11/10 | Implement the Doop designs | Phone app restyled to the canvas (tabs, keypad pairing, trackpad); TV toolbar, Reader, bookmarks; checked on the phone |
| 11/10 | Install and test on the Chromecast | Installed over wireless ADB; Widevine L1; 25/25 live checks; fixed Backspace on Google TV |
| 11/10 | Volume keys not working | Root cause: HDMI-CEC volume control off on the Chromecast; switched on over adb; app no longer shows a fake Vol 0 and warns when volume is off |
| 11/10 | Video controls, speed menu, scroll strip, volume re-check | Floating Video button and sheet; fixed speed menu and rounding; scroll strip; volume messages confirmed reaching the TV |
| 11/10 | Whole-app review | Phone: keyboard/tab bar layout, PIN keypad size, stuck spinner, auto-reconnect, forget confirm, next-episode notes. TV: error page and reload, certificate errors, link at tab limit, D-pad edge scroll. Built and unit-tested only |
| 11/10 | History, Watching notes, Quick note | History on the TV start page; notes first built on the TV, then moved to the phone (Watch notes screen with edit and delete, shared note sheet, `W` command removed); builds and unit tests pass; not run on a device |
| 11/12 | Survey of open-source TV apps on GitHub | Open-source survey section above; feature and app list given in chat |
| 11/12 | Widget and browser features from the survey | Home-screen widget; TV player handoff, maintained ad lists with per-site switch, per-site zoom, split view, site helpers; builds, 75 unit tests and lint pass; not run on a device |
| 11/12 | Revamp the phone screens in Doop, then implement them | 11 revamp frames on the canvas; Remote, Type, Apps, Choose your TV, Browser and video sheet rebuilt to match; 32 unit tests and lint pass; installed on the SCG22, not seen running |
| 11/23 | Stronger ad blocking: research and build | Own filter engine for EasyList/uBO syntax, element hiding, own scriptlets, levels and phone settings sheet; 112 unit tests, Ghostery cross-check and lint pass; network blocking and hiding checked on the SCG22, final scriptlet registration not yet |
| 12/8 | iPhone controls the TV | `atv` common module, Swift TLS/Keychain/Bonjour, Choose TV, Pair and Remote screens; 37 JVM + 34 macOS tests; ten by-hand checks pass on the iPhone; found the TV keeps one client per certificate name |
