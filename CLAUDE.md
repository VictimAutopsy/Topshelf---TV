# TopShelf: notes for working on it

TopShelf is Chad's own Android TV launcher for his Google TV Streamer (Java views + a WebView page), plus the same
APK on his phone. He tests changes on the TV and sends "running reports" (diagnostics) back.

## Repositories

- **Topshelf---TV** (this one, public): the full source. Nothing private ever goes here.
- **TopShelf-Updates** (private): `TopShelf.apk` + `latest.json` (what the TV's updater installs), `reports/`
  (diagnostic reports and screenshots the TV uploads), and `signing/` (the signing key and its password).
  Clone it next to this one: `../topshelf-updates`.

## One copy of the code (always)

GitHub is the only real copy. Several chats work on TopShelf, and an older chat may still have its own stale copy.
- **Before changing anything:** `git pull --rebase origin main` here, and `git -C ../topshelf-updates pull --rebase`
  (or clone both fresh). Never build from a copy that isn't up to date with GitHub.
- **Before building:** pull again (another chat may have pushed meanwhile), merge, and build from that.
- `tools/publish-update.sh` refuses to publish when the source has uncommitted changes, isn't pushed, is behind
  GitHub, or when the version isn't newer than the published one. Don't work around it: pull, rebuild, push, publish.

## Build and publish

1. Get an `android.jar` for API 34 (for example `android-34/android.jar` from github.com/Sable/android-platforms).
2. Tools: `sudo apt install aapt dalvik-exchange zipalign apksigner openjdk-17-jdk` (and node, for the JS check).
3. Pull both repositories, then take the version number to build from `"next"` in `../topshelf-updates/latest.json`
   (older files without it: `"code"` + 1). Each publish also uses the number after it, for the safety net below.
4. Build: `bash build-local.sh /path/to/android.jar <nextCode>`. It finds the key in `../topshelf-updates/signing/`.
5. Commit and push the source here, then publish: `tools/publish-update.sh "what's new, in plain words"`
   (copies the APK and `latest.json` into the updates repository and pushes it; the TV offers the update).
   Set `TOPSHELF_SDK=/path/to/android.jar` when publishing: the script then also rebuilds the previous version with
   the next number as `TopShelf-fallback.apk` (the safety net: TopShelf goes back to it by itself if a new version
   keeps crashing as it starts, and from Settings › Updates › Go back to the previous version).
6. TopShelf sends a daily flight-recorder summary to `reports/flight/<day>-tv.json` in the updates repository
   (timings, buffering, smoothness, memory, crashes, which screens are used; never what's watched). Read those
   before and after a change to see what it did.
   Since 1.0.390 it also has `slowFrames`: for each screen, which part of making a frame took longest when one was
   slow ("title page · drawing", "… · the app was busy with something else"), and frames over 0.1 s are in a
   report's events as "slow frame: …". Use it to find what to fix before changing draw code for speed.

Shortcuts (1.0.578): `tools/release.sh "what's new" [-m "commit message"]` does steps 1–5 in one go (pulls both,
takes "next", runs the checks, builds, commits app/ tools/ CLAUDE.md, pushes — building again if another chat pushed —
and publishes with the safety net). `python3 tools/report.py [day] [--csv DIR]` reads the reports (and `tools/ask-tv.py` asks the TV for a look, see below): a day's flight
summary against Chad's targets and the day before, the latest self-check, and glitch/crash reports since (with the
"busy:" hold-ups), and with --csv writes the health dashboard's rows. `publish-update.sh` retries its push when the
TV's uploads win the race.

Before publishing, run the checks (GitHub runs them on every push too, see .github/workflows/checks.yml):
`bash tools/checks/run-all.sh /path/to/android.jar` — compiles, every page script parses, every setting is in a
Settings section, report scrubbing removes keys and logins, and the page opens without a script error.

Quick compile check without building:
`javac -nowarn -encoding UTF-8 -source 8 -target 8 -bootclasspath $SDK -d /tmp/c -cp app/libs/media3-classes.jar $(find app/src/main/java -name '*.java')`

## Code rules

- Java 8 source: no lambdas (anonymous inner classes), minSdk 26 (nothing newer without a version check).
- Sizes are in rem: R = min(width/120, height/67.5); helpers `h.px()`, `h.at()`, `h.text(typeface, sizeRem, color)`.
- Colours, small text sizes and timings come from the shared steps in `Ui.java` (`Ui.WHITE_60`, `Ui.TEXT_M`, `Ui.SLIDE`…): use the
  nearest step, not a new number. `python3 tools/tokens.py <file.java>` swaps a file's literals for them. Every screen
  has been through it (1.0.386); text drawn on a canvas (Sports, Standings, parts of the title page) still has its own sizes.
- Settings on the TV (NativeSheet) is Chad's design: the sections in full down the left with the chosen one's settings
  beside them. OK on any setting with choices (two included) pops a panel out on the right (the sections shrink to
  icons) with what it does and its choices: ▲▼ and OK choose, Back closes. Nothing changes with ◀ ▶ or in place on a
  TV (he didn't want to step through choices). The panel's words come from `assets/setinfo.js`: only write what the
  code really does, and give a new setting an entry there too — one whose `cycle` calls `B.` needs its `opts` listed
  there, or it can't get the panel (see `nhSheetChoices` in nativehome.js for how a choice is set).
- The flight recorder only counts a frame as late when it's in a run of frames (the one before it under 60 ms earlier):
  lone redraws report long times that aren't stutter. Numbers from before 1.0.410 over-count for that reason.
- On a phone (`h.phone`, `!act.isTv()`) TopShelf is a standalone app for movies, shows, sports and Live TV, not a launcher:
  no apps, app bar or All apps, and upright the tabs are always a full-width bar along the bottom (`h.BOT` rem to keep
  clear above it, `h.TOP` rem for the camera cutout). Movies and TV Shows slide freely under a finger there (`NativeHome.Free`: `touchDown`, `drag`, `dragEnd`, implemented by `NativeVod` and `TitleView`; screens without it still get the remote's steps from `NativeHome.touch`), and upright the screen is 46 rem wide. A phone is browsed upright only (Chad chose it); a movie, episode or channel full screen turns it sideways (`h.videoTurn`), and Home is not made again for that turn. The phone's Home is a `NativeVod` page too (`vodH`, `home` flag: featured title with Watch now / More details, Continue watching, rows of movies and shows), not the photo Home. A phone never hands a title to Nuvio or Stremio (Chad: it should work like the TV, with his debrid addon): it keeps its own addons, added from Settings › Addons › Add addons, which opens the addons page in the phone's browser from its own LinkServer (`/addons?here=1`). An upright phone's Live TV has no time grid (Chad's call, 1.0.446; the TV keeps its traditional guide): under the preview (which starts below the camera cutout, `PV_TOP`) the groups are a row of chips (`ChipsView`: tap opens one, hold is its menu) and the channels an "on now" list (`NowView`: number, logo, the show with how far through it is, what's next or the live score; a tap plays it in the preview and again goes full screen, hold is the channel's menu, the arrow at a row's end opens what's on later there, and a tap on a later show is its menu for a reminder or recording). `NativeLive.nowList` switches it; the grid is still made and kept hidden, and the list follows it through `GuideView`'s `invalidate`/`build`/`reveal`/`setVisibility`. The phone's tabs are one flat dark bar flush with the bottom edge, the open tab white under a line of the look's highlight (`NativeHome.ThumbBar`, picked from the same sketch). Home's remote, Search and Settings buttons there are plain icons at the top right on the featured picture over a soft shade, with no bar, weather or clock (he picked it from a sketch, 1.0.450; the rounded bar looked bad to him). Watching a channel full screen there, `NativeLive.fullDrag` takes every slide as one thing (1.0.444): on the timeline it scrubs and jumps on letting go (a tap there jumps too), up/down is the next/previous channel, from the left brings the channel list, to the left the channel before; nothing changes channel while the toolbar's up. The channel list and Recordings choose what's under the finger (`ZapView.rowAt`, `RecView.itemAt`) and Recordings slides freely. Sports there has a page of its own (`NativeSports.PhoneView`, 1.0.454; Chad picked it from a sketch): below the camera cutout the tabs sit on top (sliding sideways; no score strip), and under them one page slides up and down: the best game as a compact scoreboard with Watch on… and Game page buttons (`paintFeatP`), your teams as a sideways row of small cards (`paintTeamP`), the leagues as sliding chips, and the games as a list, one a row (`paintRowP`; fantasy players stay as cards, two across). Its pictures are painted off the main thread and kept with the TV's (`pic`). The TV's pieces are still made under it but not painted; the remote's ring is hidden. Standings and a game's page have phone layouts too (1.0.464, picked from a sketch): both draw at 1.3× the phone's rem (their own `R`), Standings with the leagues as sliding chips, the views as one full-width switch, one conference at a time as tabs (`pcf`, `allPanes`), a sliding table (it takes Sports' slides: `drag`/`dragEnd`) and a two-line foot; a tap there chooses a team and a tap on the chosen one opens its page (1.0.474, picked from a sketch: `drawTeamPhone` — the team across the top in its colour with the back arrow, logo large and centred, record, place and W/L squares; the leaders as three small cards; the season as one list by month (`seasonRow`), the next game marked with a Watch button, months before the last couple of results folded into an "Earlier this season" row; it slides (`tpY`), a tap on a game is the TV's OK); `GameView` is a `Free` with a back bar, the compact scoreboard (`headerPhone`) and full-width buttons (`buttonsPhone`, `tapAt`). Redone for phones area by area (all 7 steps done, 1.0.474: Sports done, a team's page from Standings included; Live TV done bar multiview, which is still the page's; title pages' smallest canvas text is a size up on a phone (`Panel.ph`, floor 1.3 rem) and a person's page slides freely too (1.0.462); Search done (1.0.468, picked from a sketch: `NativeFind` is a `Free` there — below the cutout a back arrow, the box with a clear × and a highlight line while typing, the mic; the results slide up and down and poster rows sideways; channels and shows are lists, one a row (`phoneRow`), shows split into On now / Later by `NativeSearch.phoneProgs`, a later show's bell sets its reminder (`NativeSearch.bell`); the finger that puts the keyboard away goes on to slide or tap); Settings done (1.0.470, picked from a sketch: `NativeSheet` with `phn` is a page of its own and a `Free` — a back arrow and the name below the cutout, the sections as a list with icons and a waiting update as a card, a section's settings as plain rows; a setting with choices raises a sheet from the bottom (`phoneChoices`, same `nhSheetChoices`/`nhSheetPick` as the TV's panel; a setting's own menu goes there too). The page leaves out TV-only rows on a phone (`PHONE_HIDE` in index.html: Home's photos, TV layout, widgets, weather, screensaver, bedtime) and sections left empty); the player done (1.0.472, picked from a sketch: sideways, `Bar.drawPhone` lays the standard controls over the whole screen — back arrow, Subtitles/Audio/More along the top, back 10/play/ahead 30 in the middle, the timeline and Episodes/From the start/Next episode along the foot, places in `Bar.hits`; `VodPlayer.phoneTap`: a tap on the picture shows or hides the controls (Skip intro is tapped itself), two quick taps at a side jump back 10 s / ahead 30 s; `VodPlayer` is a `Free` so dragging along the timeline scrubs)); the
  TV's screens must not change with it.
- While something loads, show its shape, not "Loading…": `Skel` (a row of placeholder cards as a view, or
  `Skel.block()` with `Skel.tone()` on a canvas, asking for the next frame while it loads). No emoji on screen: they
  come in the TV's own cartoon style. Draw a `HomeIcons` icon instead (`HomeIcons.at()` on a canvas,
  `HomeIcons.before()` in a TextView); ⚠ and ☁ are written with `\uFE0E` after them so they stay plain text signs.
- The guide's GAME tag (Chad picked it from mock-ups, 1.0.432): a show carrying one of his teams' games gets a small blue tag
  before its title (filled while the game is on, an outline before), and while it's on the tile's second line is the
  score and period in place of the times. `SportsData.guideGames` finds the shows (same matching as Sports' "Watch on…"),
  `NativeLive.askGames` asks every 30 s while the guide is up. He likes the guide's layout and look as they are: he turned
  down a picture-first redesign and three new looks.
- Game and fantasy alerts (`SportsAlert`, 1.0.442) are one small bar, 3.9 rem tall, in the chosen look: a tag naming what
  happened (the look's highlight; On Air's red bar with the slanted end), logos, the score or matchup, a short detail,
  "OK · Watch". Chad uses the On Air look (he calls it the news theme) and turned down bigger cards and a glass pill as
  blocking too much and not fitting it. Where it shows is his setting, Settings › Sports › Alert position (`S.alertPlace`):
  top right (default) or bottom middle. Mock up anything on screen in the look he uses.
- The guide scrolls on a row's edge both ways (`GuideView.reveal`, 1.0.576): moving down used to stop wherever the
  row fitted, leaving the top row cut in half under the times.
- Holding Back on Live TV's guide (0.6 s) goes full screen on the channel in the preview, or the highlighted one (Chad asked,
  1.0.444): there Back acts on release (`NativeHome.backHold`, `NativeLive.holdBack`); a short press is Back as before.
- On the TV a channel going full screen from the guide's preview grows out of it, and Back shrinks it into the preview
  before the guide returns (Chad asked, 1.0.458): `NativePlayer.zoom` moves and scales the full-screen picture only (its
  surface is never resized), `NativeLive.exitFullZoom` / `leaving`. Not on a phone (it turns sideways), nor for a
  recording, a rewound channel or the external player.
- A live channel standing still with plenty downloaded (`NativePlayer.frozenCheck`): unless its sound is Dolby it goes to
  the live point (`seekToDefaultPosition`, no restart) twice in two minutes, then starts again the same way; the sound
  steps (and sound off for a day) are only for Dolby sound (1.0.476, after Comedy Central froze on Chad and stalls went
  from 4 to 100 a day). The error tries reset after a quiet minute. The flight report counts each kind ("live freeze ·
  went to the live point", "live · fell behind the stream", "live picture stopped · …"). Stream info's decoding ways,
  last stall and last error are the channel on screen's.
- Changing live channel keeps the player (1.0.478, Chad picked it): `NativePlayer.canKeep` puts the next channel in the same
  player with its decoder kept (foreground mode) when the decoding way and sound setting match; otherwise, after an error or
  the software decoder, a new one is made as before. No picture 4 s after the video arrives → made again (`keptCheck`); twice
  in a day turns keeping off for a day (pref `nvKeepOff`). `LiveWarm` reaches the highlighted channel's server ahead (a HEAD
  for "/", never a stream: Chad's provider allows one stream at a time, so nothing may open a second one) when Live TV opens,
  the guide moves, or the full-screen bar or channel list comes up. The flight report splits each start: "live start ·
  server answered" (or "· reached ahead"), "· video arriving", "· decoder ready", "· decoder setup took", plus counts of
  "player kept" / "new player" and failed requests before the picture. Compare those before changing anything else here.
- A live piece refused outright (401/403/404/410) is tried twice, quickly (`LiveRetry`), then the error starts the channel
  again from its live point with the playlist asked for from the channel's own link (`FreshLink.fromLink`, a fresh pass;
  flight count "live · pieces refused, fresh pass"). Before 1.0.480 the same refused piece was asked for a dozen times:
  45 s of a stopped picture (glitch report, 25 Nov).
- Movie & episode player (1.0.480, from a "what basics are missing" pass Chad asked for): More › Playback speed (0.75–2×,
  kept for that title and its next episodes, back to normal when the player closes; sound passed through as Dolby can't
  change speed, so it says so and stays normal), More › Sleep timer (15 min–2 h or the end of this episode/movie: the player
  closes, progress kept, no next episode starts), Subtitles › Subtitle timing for an addon's subtitle (`shiftedCopy`: the
  file fetched, its times moved, kept in cache/subs, the player starts again at the same moment with it). Play/Pause media
  keys only play or pause; Next is the next episode. Live TV full screen takes play/pause, rewind and fast-forward keys
  too (`NativeLive.mediaKey`).
- Featured Home's game posters (1.0.482, Chad picked "A · Star players" from a sketch): a game between two teams ALWAYS
  shows TopShelf's matchup poster (`Matchup`): each team's colour panel with its official logo on top and its star
  player's ESPN cut-out photo (`SportsData.stars`: the first leader with a headshot in ESPN's summary of that game; no
  photo → the logo large and faint), VS (the score and period once it's on) on a plate in the look's highlight, at chest height and smaller since 1.0.560 (at
  half height it covered a face). No
  photos for those games, even live or finished (his choice): photos of other games, earlier meetings and
  TheSportsDB fan uploads were the "wrong pictures". Other events (races…) take only a photo ESPN files under that
  exact event (`gameArts`: event id in its categories, published after the start).
- Featured Home while its trailer plays (Chad asked, 1.0.556, every look): 5 s after the last key only the title and the
  loading bar stay — the terminal line, tag, details, buttons, hint and the rest of the rotation fade, the left and bottom
  shades lighten, the title slides down to just above the bar (`Billboard.quiet`, its own animator `infoDown`), and the
  bar fills with the trailer's progress (`TrailerPlayer.progress`, -1 for one in YouTube's page). Any key brings it all back.
- Trailers on Movies and TV Shows (posters and the backdrop) try Apple TV's first, then YouTube's, the same way as
  Featured Home (`TrailerPlayer.playTitle` / `prefetchTitle`; 1.0.482, Chad asked).
- All apps on the TV (1.0.484, Chad picked "A · Lineup" from a sketch, with "Better Move"): a full-screen page
  (`AppsPage`) in place of the old drawer pane, which is still made but never shown (`drawer`, `drawerGrid`; Home's own
  tiles are now the app bar's only). The look's tag "ALL APPS" and the count, the order switch (Your order · A–Z ·
  Most used, pref `ui.appsSort`), RECENT (the five opened last, from `ui.used`: `NativeHome.noteUse` counts every
  launch) and EVERY APP six across in smaller tiles with every name showing (`TileView.setLabelRest`), Settings last,
  a bar of the look's highlight under the one you're on. Open while `appsWanted`; NativeHome hands it the remote's
  keys (`move`/`ok`/`back`/`hold`). Move: the others slide out of the way, OK drops, Back puts it back (`cancelMove`).
  He did NOT pick: unhiding from the page, dropping the Settings tile, opening on the last app's tile in the grid.
- Streaming service tiles on Movies and TV Shows (Browse row, 1.0.502, after five tries at making them on the TV): the
  service's colour edge to edge with its official wide logo, both kept in the app (`assets/services/*.png`, colours and
  sizes in `NativeVod.SERVICE_LOOK`, same order as `Feeds.SERVICES`). Chad wants it permanent: don't go back to building
  them from TMDB's square icons or network logos (boxes, smears, wrong colours). Sources: Netflix, HBO Max, Disney+,
  Paramount+ (white) from the tv-logos collection on GitHub (raw files); Peacock TMDB's wide logo; Apple TV from the
  simple-icons package (white); Hulu and Prime Video lifted off their official TMDB icons (background taken away, nothing
  redrawn). A new service needs its own file there, checked by eye on its colour before shipping.
- Neon Grid, the cyberpunk look (Settings › Home › Look, `look` = "neon"; Chad picked "C" from the proposal canvas
  "Cyberpunk theme": Neon Grid with Netrunner's touches, Full motion by default, every tab including Sports). Built on
  On Air's structure: `GlassPanel.airLike()` is On Air or Neon Grid, so every On Air branch draws it; `neon()` for its
  own bits. Palette `GlassPanel.NEON_*` (magenta #FF2E97 highlights = `airColor` while chosen, cyan #19E6FF wires and
  focus, violet-black ground), `Chamfer` buttons (two corners cut), `Wire` panels (cyan hairline, magenta tab), fonts
  Chakra Petch (fReg/fMed/fSemi), Orbitron (`fDisp`) and JetBrains Mono (`fMono`), all OFL in assets/fonts. Focus is
  `GlassPanel.LockOn` (cyan outline, brackets snapping in, one scan band; only that card redraws). Netrunner touches:
  terminal prompt lines (`chad@topshelf:~/movies $ …`), `//` separators, [bracketed] tags, segmented meters, a lit
  label under what you're on, type-on titles with a cursor, a rolling scan bar. 12-hour times (his). Built in stages:
  1 foundation (1.0.504: look, fonts, palette, shapes everywhere, lock-on on Movies/TV posters); 2 Home (1.0.506, `NeonHome`: HUD corners (no grid
  floor: Chad found it got in the way of trailers and posters, 1.0.508), prompt line, type-on title, buttons `> WATCH NOW` / `[ MORE DETAILS ]`
  with lock-on, rotation as a numbered log with segmented meters; Home's clock is the readout; it sends one
  half-size picture of itself per version as `shots/…-neon-home.png`); 3 Movies & TV Shows (1.0.510: row headings with
  their folder in mono cyan (`NeonHome.heading`), the lit magenta name under the card you're on (`NativeVod.placeLit`;
  not wide cards or tiles), Top 10 numbers in mono, a blinking terminal line under the page's name on the TV); 4 Live TV (1.0.512, layout unchanged: in `GuideView`
  `tile`/`wire`/`brackets` — cut tiles with a cyan hairline, the show you're on magenta with cyan brackets, cyan GAME
  tag, a cyan now-line with the time on the chip, mono times); 5 Sports (1.0.514: `SportsLook.look()` swaps
  the ground/cards/edges, GOLD→cyan and LIVE→magenta for Neon Grid (those colours are no longer final: classes copy them
  per instance), `ring` draws cyan brackets, Standings' playoff rail and up/down bars cyan/magenta (1.0.538; every look: hockey's L10 comes as "6-3-1, 13 PTS" and is cut to the record, and a figure too long for its column is drawn a size smaller, 1.0.548; hockey's DIFF is goals for less against, ESPN's "differential" being per game, 1.0.550), `ctrl` and the scoreboard are cut, `badge` is a white hexagon with a cyan
  edge behind logos, the win chance is ten segments, `~/sports $` before the tabs); 6 the rest
  (1.0.516: Settings › Home › Neon motion, Full / Calm, `S.neonMotion` → `GlassPanel.calm`; Full has the glitch cut on
  changing tab (`NeonHome.glitch`: five thin bands, three jumps, then removed), the rolling scan bar on Sports and All
  apps (`NeonHome.ScanBar`, one gradient moved; not over Home, Movies or video), type-on titles and snapping brackets;
  prompts on Settings, All apps and Sports, Search typed in mono. Alerts, dialogs and the player's pop-ups take the
  look through the On Air branches, `Chamfer` and `Wire` from stage 1).
  Gap pass against the sketches (1.0.518, Chad: "a lot missing"): Home — the tag on a magenta slanted plate plus
  `[ MOVIE ]`, always the typed title (no logo art), magenta glow, ★ cyan (`NeonHome.metaLine`), the rotation as a
  two-line log with a ten-block meter at rest (`drawLog`; the named strip when you go down), LIVE breathing; Movies &
  TV — cut posters with cyan hairlines (`RoundFrame`, `NeonHome.Hairline`), typed title without logo art, terminal
  details and `[OK]` hints (`NeonHome.keys`), the prompt beside the page name, magenta progress, the lit name in
  plain magenta text, no plate (wide cards too; Chad took the plate off, 1.0.536); since 1.0.538 (his glitch report: names clipped or overlapping) a wide card's is two lines in its caption's own place and width, a poster's one line tight under it, as wide as the poster and the next one (1.0.542), that shrinks before it's cut, its box never squeezed by the strip (1.0.544: the letters' bottoms were cut), poster rows 1.6 rem taller in Neon Grid for it (1.0.572, `rowH`) (`placeLit`), Top 10 as "01" on the poster (no number column); Live TV — LIVE TV in the display
  face with `~/live $`, the details panel in mono/Orbitron, a cut cyan frame and `[● LIVE]` on the preview (no melting
  edges), `>206` in pink, the live score in pink mono, a hairline under the times; Sports — Chakra Petch everywhere
  (`SportsLook.neonHeavy/neonCond`), SPORTS title, cyan tab you're in, row headings with folders, cut cards with
  hairlines, a bar down your teams' cards, the side ahead in cyan, `[● LIVE]`, the lit name under the card (plain text since 1.0.540); alerts,
  Settings' surfaces and section names, app tiles (lock-on / hairline) and loading shapes too. Not done on purpose:
  scanlines and the clock readouts over Home (trailers; the bar has the clock).
  1.0.520: the top bar's tabs and buttons cut, not round (`NativeHome.neonCut` in `pill`/`TabBg`/the round buttons;
  the tab you're in cyan, capitals), panes' grounds cut to their wire (`GlassPanel.PanelFill`), a letter-sized cursor
  (`NeonHome.Cursor`), dash row headings, a violet shade over Movies & TV backdrops; `NativeHome.shotLater` sends a
  half-size picture of the whole screen per screen and version (`shots/…-neon-full-<tab>.png`) — check those
  against the sketches.
  1.0.522: the lock-on follows the cut shape (Chad: the outline stayed square) — `GlassPanel.brackets` bends the
  brackets round the two cut corners, used by `LockOn`, `SportsLook.ring` and the guide; app tiles cut
  (`TileView.card`), All apps' order chips and headings, Settings' values in mono capitals, the Live preview's frame
  also while nothing plays.
  1.0.524 (Chad: the guide "doesn't look anything like the design"; Settings "still carries On Air"): Live TV on the
  TV takes the sketch's layout in Neon Grid — the preview at the top LEFT (`pvLeft`, `PV_L`; it grows from its left
  side: `NativePlayer.pvPivotLeft`), what's on beside it at the right with LIVE TV above, a plain violet-black ground
  with a magenta glow (no backdrop picture), no row highlight (only ">206" in pink), logos on dark plates, all shows the
  same dark tile with a cyan hairline and no progress bars. This overrides "layout unchanged" above for Neon Grid
  only; the other looks keep the old layout. Settings in Neon Grid: every setting its own cut box
  (`NeonHome.RowBox`), the one you're on magenta-outlined on a magenta tint (no slanted On Air bar), the section's
  name cyan in the display face, choices as boxes with the chosen one filled magenta, dashes for group headings.
  1.0.526: the Neon Grid preview's picture is cut to its frame (BgView paints the ground over its two cut corners; the
  loading cover is a `Chamfer`), and grown it stops 3 rem below the top edge (`PV_TOP` 3 in Neon Grid; it
  ran off the top before); since 1.0.578 its bottom is 1.2 rem above the guide (`BIG_H` from `GUIDE_Y`): grown it ran
  into the guide and the time chip and playlist tab sat over the picture (Chad).
  1.0.528: the title page and Choose a stream in Neon Grid (Chad: "basically unchanged") — `TitleView.Panel.box` /
  `shape` cut every box and picture, `lockOn` replaces the white ring, `nc()` makes the page's near-black violet-black,
  the name typed in the display face with a terminal line (no logo art), mono details and `[KEY]` hints, headings with
  a dash and folder, seasons magenta/cyan, the streams panel with a cyan wire, magenta tab, `~/streams $` line, cut
  stream cards with hairlines, `[ BEST PICK ]` magenta, the addon's words in mono; the guide's playlist list
  (`CatView`) cut rows with the magenta raised group and brackets. Snapshots: `neon-full-title`, `neon-full-streams`.
  1.0.530, a sweep of every screen (Chad: "go through the entire thing again"): every rounded box drawn on a canvas
  goes through `GlassPanel.rr` and every plain shape drawable is `GlassPanel.gd()` — both cut in Neon Grid (round
  dots stay round), so no screen keeps round corners; the movie player (magenta timeline, cyan diamond, cut buttons
  with brackets, display-face title, Skip intro / Up next), Live TV full screen (controls, banner, channel list) and
  Recordings, Search (lock-on, wired box), pop-up menus (magenta box), dialogs' titles, toasts (wired, magenta tab),
  the floating bar's tabs and its clock/weather in mono, Settings' values in mono.
  1.0.532, a second full audit (Chad: "go through the entire thing again meticulously"; four area audits, ~90
  leftovers): `GlassPanel.rr` now cuts square boxes too (On Air's corner of 0 reached Neon Grid as plain squares; thin
  bars stay square; since 1.0.570 a cut is 30% of the narrower side, not the height — the pause sign's bars were slivers); `NeonHome.keys` brackets arrows and lone keys and keeps the words' case; `NeonHome.Hide` hides the
  glow of letters not typed yet (the typing title showed as a magenta ghost). Fixed per area — player (Up next, pause
  and opening screens, lit buttons' brackets, menus), Live full screen (tune-in card, stream info, toolbar's Go live
  and buttons, recordings, banner), NativeStats, Multiview (looks.css `body.look-neon:not(.portrait)`), the title
  page/streams/person page (cast, buttons, badges, reviews, about, stream labels), Movies & TV backdrops (cache keys
  carry the look), side menu `RowBox`es, classic widgets, Top Shelf row, app tiles (no gloss/shine/rim), All apps,
  Billboard shades/hint, Addons, Doorbell, Assistant, QR card, photo mode/screensaver, dialogs' tables, Search
  (backdrop, headings, tiles, hairlines), Settings' grounds and text box, Sports (WATCH ON button, side cards,
  edit/fantasy cards, mono times, violet grounds), GameView and Standings (hairlines `SportsLook.hair`, headings,
  win-chance chart, chips), alerts' hint. Live TV's "LIVE TV" name is hidden in Neon Grid (it sat under the top bar).
  1.0.534, refinement (Chad: "find anything wrong or out of place … and things that can be done better"): from the
  flight report — the title page had the most slow frames ("the graphics chip"): its Neon title is laid out once per
  title (not every frame), and cut shapes never carry a paint's shadow (`GlassPanel.drawCut`: a path's shadow is done
  without the graphics chip each frame); typed titles take about a third of a second and keep their glow off until
  whole (`NeonHome.Typer`). From the snapshots — Top 10's "01" on a dark cut plate (posters' own badges sat under
  it), the rotation log names what comes next (not just MOVIE / TV SHOW), playlist group names without emoji
  (`NeonHome.plain`), the guide's favourite stars pink and bells cyan, "[OK] twice for full screen". More snapshots:
  `neon-full-player`, `-live-bar`, `-menu`, `-dialog`, `-search`.
  1.0.540 (Chad: take the plate off Sports too, "continue to refine and upgrade"): Sports' lit name under the card
  is plain magenta text like Movies & TV's (`litChip`); on Movies & TV the terminal line beside the page's name fades
  while the top bar is down (it ran under the tabs: `NativeVod.barsHidden`); dialog buttons "> INSTALL NOW" /
  "[ LATER ]"; Settings' foot names keys in brackets (`NeonHome.keyWords`); snapshots skip a screen already gone
  (`NativeHome.Still`) and put video holes on the dark ground (they came out white).
  1.0.566, "blow my mind" (Chad picked six of eight from a list): decode titles — every title (Home, Movies & TV's
  header, the title page) scrambles through cyan glyphs and locks in letter by letter in ~0.46 s (`NeonHome.Typer`,
  `scramble`, `Scramble` keeps each letter's width; `TitleView` builds a scrambled layout while it runs); holo tilt —
  the card you land on leans in from the way you came and springs flat (`GlassPanel.holo`, view rotation only) with a
  pink/cyan split of its outline for a moment; focus trail — cyan streaks back toward where you came from, drawn by the
  lock-on itself outside the card (`LockOn.came`; Movies & TV, All apps); colour-reactive glow — the backdrop's main
  colour picks one of the look's neons (hot pink-red, pink, violet, electric blue, cyan: `GlassPanel.neonFor`, 144
  pixels) for the lock-on and the titles' glow (`accent`, each page keeps its own: `myAccent`); UI sounds — synth
  blips made in code, written as tiny WAVs to the cache, played by a SoundPool (`NeonSound`: move/OK/Back on keys in
  `MainActivity.dispatchKeyEvent`, a sweep on changing tab; never over video; Settings › Home › Neon sounds); boot
  screen — a start from nothing shows `NeonBoot` (TOPSHELF//OS, lines resolving [ OK ], the last waiting for Home, then
  [ ONLINE ] with a chord and a glitch away) in place of the last picture, when the look was Neon Grid with Full
  motion last time (prefs `neonBoot`, `neonSfx`, written by NativeHome). Not picked: a status line, signal-acquire on
  channel change.
  1.0.568, a design review (Chad picked three of four): row and section headings are just their name (no
  "~/movies/up-next" folder after them: `NeonHome.heading` keeps its signature, returns the name); terminal prompt lines
  stay on Home, Sports and Settings only (gone from Movies & TV's header, the title page, streams panel, All apps, Live
  TV); the small text people read (the lit name under a card, Home's rotation log, Sports' lit name, Settings' values)
  is Chakra Petch in normal case a size up, not small mono capitals (prompts and key hints stay mono); on Home the
  prompt line and the [ MOVIE ] tag are smaller and dimmer so the title carries the screen. Not picked: keeping cyan
  for focus only (hints, wires, weather stay cyan).
  Every effect moves small things or one ready-made picture: never a full-screen redraw every frame (the boot screen
  is the one exception: a few lines of text at ~8 frames a second for the seconds a start takes).
- Going round (Chad asked, 1.0.562): lists and menus go from the bottom to the top and back (Settings' sections, rows
  and choices, pop-up menus, Live TV's groups and channel list, Addons, a team's page). The top bar goes round sideways
  (◀ on Home → the last button, Settings; ▶ on it → Home); the side menu up and down. On tab pages (Movies & TV rows,
  the guide's channels, Recordings, Standings, Search results, a title's streams) ▲ at the top still leaves for the top
  bar / the area above (his choice) and ▼ on the last goes round to the first.
- Hold-ups: since 1.0.558 `FreezeWatch` asks the main thread every 0.1 s and, stuck 0.35 s, logs where once per stall
  ("busy: the app was held up in NativeVod.x:123 ← …"; ≤30 an hour, a place not again within a minute) — read those
  before changing code for the slow frames' "the app was busy with something else". First find (1.0.564): the Neon
  snapshots' PNG compress ran on the main thread (0.7 s stutters on Home/Movies/title page each new version); now off
  it in `Bridge.reportPic`, and screens ask `Bridge.picWanted` before drawing one.
- Freezes: `FreezeWatch` notes the main thread's stack when it hasn't answered for 3 s (prefs `lastFreeze`, a `freeze:` event),
  and the crash report carries it plus the main thread's part of Android's trace (`MainActivity.traceOf`; it used to be cut
  before any thread).
- One screen: a second MainActivity made while the first is alive (seen after updates: BootReceiver opened it, the next
  Home press built another — start-up picture, rows loaded again) brings the first forward with its intent and closes
  before making anything (`MainActivity.handOver`, 1.0.554; it logs the launch: "screen: a second one was asked for").
- Claude's look (Chad agreed, 1.0.580): `python3 tools/ask-tv.py look <screen> [keys] | selfcheck | events` writes a
  request to requests/pending.json in the updates repository; TopShelf (`RemoteLook`) reads it every 3 minutes and does
  only those three things — a look shows one screen (home, movies, series, sports, standings, live, settings, title;
  arrows in keys "d4r2") through the self-check's steps (`SelfCheck.look`), takes its picture and goes back Home, only
  at the self-check's quiet moment (`readyForSelfCheck`: nothing playing, no button for 25 s), any button stops it;
  events go any time. Answers: reports/requests/<id>(-<screen>.jpg|-events.json|.json). Settings › System › Help ›
  Let Claude look turns it off (`S.claudeLook`). Use it after a look change to see the screen it touched.
- Found with Claude's look and the 1.0.580 self-check (1.0.582): guide titles lose a raised-letter tail ("ᴸⁱᵛᵉ", "ᴺᵉʷ"
  counts as new) and descriptions' "--" becomes "—" (`LiveTv.raisedTail`); channel names get network short names back in
  capitals ("Fx West" → "FX West", `LiveTv.caps`); the title page's hint shade is solid under the words (they sat over
  the cast's faces); matchup poster logos sit below Home's top bar and inside the right edge (`Matchup`, "|v3"); Home's
  "[ NHL ]"/"[ TV SHOW ]" hidden when the tag already says it; Sports' kickoff too long for its column is "THU 8:15 PM";
  Standings' chosen row inset so its brackets stay in the panel; during a self-check or look `FreezeWatch` names
  hold-ups from 0.12 s (Settings' late frames were under 0.35 s and never named).
- Fuller rows on Movies & TV Shows (1.0.584, Chad: rows had 10–12, services "barely any results"): TMDB rows (services,
  in theaters, airing, coming soon) ask for 4 pages (up to 80 titles) instead of one, the IMDb lookups go six at a time
  through one shared pool (`Feeds.POOL`) and are kept on disk (`files/tmdb-imdb.json`); service rows count flatrate,
  free and with-ads; Cinemeta rows ask for more pages ("&skip=N") up to about 100 (`Feeds.morePages`); Trakt's weekly
  and anticipated lists 60. A row that still comes back under 25 logs "vod: a short row · type · name · count".
- Service pages and View all (1.0.586, Chad picked them): on Movies & TV Shows a streaming service's Browse tile opens that
  service's own page (`sub` = "svc:<n>", `buildService`: New on… (TV: New episodes — an episode airing from two weeks
  back to a week ahead — and New shows), Popular on… (the tab's own row), Top rated on…, and its genres, all TMDB
  discover); the last card of any poster or wide row from a list (not Continue watching, My List, Coming up, Top 10,
  tiles, Claude's picks) is "View all" (`withMore`), which opens every title in that row seven across (`sub` = "all",
  `gridRows`; rows `grid`: down keeps the column, the ends carry on to the next/previous row) and loads more as you near
  the end (`gridMore` → `Feeds.more`: TMDB 3 pages at a time, Trakt the next page, Cinemeta/addons "skip"). Back goes
  back a page (`subStack`, `leaveSub`), to the row and card you came from. Without a TMDB key a service tile still
  jumps to its row.
- View all on the TV is its own page since 1.0.588 (`AllPage`, one canvas; Chad didn't like the rows version and
  picked all four sketches from the "View all redesigns" canvas, with a setting): Settings › Movies & TV › View all
  layout (`S.allLook`): Poster wall (`wall`, 8 across, the title named in a bar along the foot), Grid and panel
  (`split`, 5 across + a panel with picture, details, description), Picture on top (`hero`, backdrop and details over
  an 8-across grid with a rail), Wide pictures (`wide`, 4 landscape cards named underneath). NativeVod hands it the keys
  while `allTv()` (▲ off the top → top bar, ◀ off the first → side menu), its rows stay empty, `gridMore` → `grew()`.
  A phone keeps the rows version (`gridRows`), and the setting is hidden there (`PHONE_HIDE`).
- Glitch reports: holding the remote's ★ 0.8 s sends one from any screen with a picture of that screen (Chad picked it,
  1.0.552: `HomeRedirectService` → `MainActivity.glitchFromStar`; another app in front: no picture); a short press is
  still the assistant. Settings › System › Report a glitch too.
- A new playlist link (18 Dec, Chad: his favourites vanished after he changed his M3U link): favourites, recents, hidden
  channels and the last channels are kept by the channel's address, which carries the login and server. Opening Live TV
  matches any of them no longer in the list again (`NativeLive.rematch`): by the Xtream stream number, else by name
  (favourites' names are kept in `ui.favNames`), and saves them under the new address; ones that match nothing stay. A number listed in several groups (same server) is one
  channel and matches its first (1.0.598: 1.0.596 skipped those and found 1 of Chad's 10); the event says why any didn't match. The matching runs once per channel list (1.0.600: left with unmatched ones it ran on every opening of Live TV, a 0.9 s hold-up on the screen's thread). The playlist is downloaded again about hourly, each time a new list: since 1.0.608 the same addresses missing from a list of the same size, first and last channel (`matchedKey`) don't run it again (three 0.4–0.7 s hold-ups on the guide, 27 Dec).
- From a review (26 Dec, 1.0.602): a new playlist link also moves recordings still to
  come, series rules and reminders (`NativeLive.rematch` → `Recorder.readdress`, `Reminders.readdress`); subtitles sit above
  the movie player's controls while they're up, TV only (`VodPlayer.placeCues`); `NeonSound` plays off the screen's thread;
  `NativePlayer.stopPlayer` always reaches `release()`. Memory lines name more parts (code, stacks, system, swapped, native,
  threads), also before and 20 s after the doorbell's live video: memory went from ~450 to ~1000 MB on 24 Dec and stayed. The
  doorbell's live view is a suspect, NOT proven: read those lines before changing anything for it.
- Faster movie starts (1.0.602; Chad left the picks from the review to Claude; median first picture was 8-9 s): a show's page asks for
  its next episode's streams as it opens, as a movie's did (`TitleView.gotMeta`); once the addons have answered the best stream's link
  is resolved (`readyBest` → `Addons.readyUp`), but ONLY one marked as ready on the debrid or played last time: asking for another
  could start a download there just from opening a page. Resting 0.9 s on a Continue watching card does the same (`NativeVod.cwReady`).
  The same question already on its way to an addon is waited for, not asked twice (`Addons.asking`). A movie starts with 2.5 s loaded,
  not 1.2 (one stopped for 4.6 s just after starting). The flight report splits it: "movie start · server answered / video arriving /
  decoder ready". Also: "UNCACHED" streams no longer get the Cached label; a channel listed twice under one name is last in "Watch on…"
  as "second copy" (kept as a spare); recent searches keep the name chosen, not the letters typed.
- Trakt, deeper (1.0.604; Chad picked the watchlist, hiding watched titles and rating from a list): Trakt gives `/sync/watched/…`,
  the watchlist and ratings in pages since summer 2026 (100 a page unless asked for more, seasons only with
  `extended=progress`): every sync said "100 episodes watched". `Trakt.paged` fetches them all or fails, never half a list.
  `Progress.mergeWatched` adds to the ticks and takes away only what Trakt itself dropped (it used to replace them whole).
  A show whose aired episodes are all watched counts as finished (its own id is in the watched set). Kept in
  files/trakt-state.json. The history is asked for when `last_activities` moved, else twice a day. My List and the
  watchlist are the same both ways (`listSync`): Trakt drops a title from its watchlist once you start it, that one stays
  on My List; many missing at once is taken as a fault and put back, not deleted on Trakt; My List holds 200. Changes that
  couldn't be sent wait in the pref `tk.pend`. Settings › Movies & TV › Watched titles (`S.hideSeen`, off by default) and
  Ask for a rating (`S.askRate`): once per title, as a movie or a show's last episode ends; any time from a poster's menu.
- Finished titles carry a small check mark (1.0.606, Chad said yes): `SeenMark`, drawn by `RoundFrame.seen` (Movies & TV
  Shows, Search), View all, and a title page's / person's rows; the look's cyan in Neon Grid, green otherwise. It sits on
  the right edge just under the top, because his poster art has badges along the top and the rating along the foot. Not in
  Continue watching or Coming up. A show counts once every episode out so far is seen: Trakt's sync says so, and
  `TitleView.noteShow` for what's watched or marked here.
- Finished means in the credits: where IntroDB marks them, else the last 8% (at least 1.5, at most 8 minutes), not "the last 4
  minutes" (1.0.604, `Progress.done`). Next episode and Skip credits mark the episode after closing, which wrote over it.
- "Pictures while you skip" was already there (the film itself jumps as you go along the timeline), but hard to find: ◀ ▶ with
  the controls away skipped once and then walked along the buttons. Now it goes on along the timeline (1.0.604), and
  each spot's picture gets up to 1.2 s to arrive before the next is asked for. Don't add separately fetched pictures.
- Recordings (1.0.604): a game that's still going at the end of its slot is recorded on, 10 minutes at a time (up to 4 hours),
  by the Sports tab's scores (`SportsData.stillOn`; one it doesn't follow with "vs" or "@" in its title: 30 minutes
  once), never into another recording. What's to come follows its show when the guide moves it (`Recorder.retime`), and two at
  the same time on different channels are pointed out as you set the second.
- The Sports index of the guide is made again when a new guide was downloaded or after 3 hours, not every 10 minutes (a second's
  work each time, all day while a channel was on).
- The way of driving the decoder isn't remembered any more (1.0.610): each play starts on way 0, and a stall moves only that play
  to way 1. It used to be saved for every channel for good: one stall on 25 Dec left the TV on way 1 (no asynchronous queueing),
  and frames were dropped from then on (0 in every glitch report before, 6% on 27 Dec, about 30% on TLC on 28 Dec with 23 s
  downloaded). The events now say "video: stuttering, …" and a report's player state has `way`. Freezes the same evening were
  something else: the provider refusing connections and pieces (509, too many streams; the account allows one).
- Diagnostics: `Diag.ev("...")`. Lines are scrubbed of keys and logins, but don't log full stream or addon links anyway.

## Working with Chad

- Present new ideas to him first and build only the ones he picks. Bug fixes and things he asked for, just do.
- He cares more about features and how they work than about new looks. Don't restyle things he didn't ask about.
- After a change: build, publish, and tell him briefly what changed and that it isn't tested on the TV yet.

## Security and privacy (always)

- Never commit the signing key, passwords, tokens, API keys, debrid keys, IPTV logins or personal details.
  The key lives only in the private updates repository.
- Debrid keys in addon links and IPTV usernames/passwords stay out of logs and reports.
- Passwords for outside services (Ring, Stremio, Reddit, Trakt) are never stored; only the tokens those services
  hand back are, on the TV. Ring's password passes through its setup page once.
- The phone link only obeys paired devices; setup pages need the one-time key from the TV's QR code.
- Page content from outside (addons, IPTV, EPG, ESPN, Reddit) is always escaped with `esc()` before it goes in HTML.
- No torrent engine, no recommending piracy addons, no use of Nuvio's private backend.
- Don't redraw brand logos (official logos from TMDB/ESPN are fine); designs don't imitate other companies' branding.
