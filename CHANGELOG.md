# Changelog

Newest first. One entry per release you tag on GitHub (not one per build).
Copy the entry into the release notes: the in-app updater shows that text.

## 1.58.3
- Improved: lyrics now glide to the next line instead of hopping there, with the lines below following a little after.
- Fixed: lines no longer jump when a backing vocal (the small line in brackets) starts or ends. Backing lines now keep their place, dim until they are sung, so the lines around them stay still.
- Improved: Styrics can now give other people their own publish key. When one of them sends lyrics from the editor, the app says "Sent for review": Styrics serves those lyrics only after the owner has checked and approved them.

## 1.58.2
- Improved: small changes to how lyrics are displayed.
- Improved: Settings are tidier. The long Playback list is split into Playback, Audio, Lyrics and Player. Smooth speed changes is no longer a switch; it is always on.
- Improved: the Custom color setting only shows when the Custom color style is selected. The crossfade and car cover logs were removed from Settings.
- Fixed: the VIDEO tag on songs and the YouTube search screen (filter chips, text cursor, selection handles) kept their old colors instead of following the app colors. Checkboxes and radio buttons now follow them too.
- Fixed: the frosted speed / equalizer panel on the player now fades its blurred background together with the cover when you switch between the cover and the lyrics, instead of changing late or getting stuck blurred or clear.
- New: tap a word in the line that is playing (or in a line you just tapped) and the song plays from that word. Tapping any other line still starts from the beginning of that line.
- Fixed: after a seek (tapping a line or moving the seek bar) the lyrics followed the player's old position for a second or two, then jumped to the right place. They now go straight to the new position. The lyrics also no longer bob up and down about twice a second while a line is sung, most of all at speeds other than 1x: they now follow the player's position smoothly instead of in steps.
- Fixed: tapping lyrics often did nothing. A tap between two lines, or a little above or below a line, now counts for the nearest line, a small wobble of the finger is no longer taken for a scroll, a short tap that the player's own swipe gesture cancels still counts, and a slightly longer press no longer turns into a long-press too early.
- Fixed: the first word of a row glued to the word after it while it was being sung (for example "Someonesaid"). A word now only grows into the gap that is really free around it.
- Fixed: lyrics words jumped around and the whole line slid sideways while singing (the 1.58.1 pushing was too strong). Nothing is pushed now: the word being sung only grows as far as the gap around it allows, so it never touches its neighbours and the text stays still.
- Fixed: letters with marks on top, like the hamza in أ, were cut off at the top when the line above was the one being sung. Every row is now drawn whole, so nothing is clipped and no row is drawn over another.
- Fixed: Arabic letters lost their joins while a word was being sung. Arabic words now grow as a whole and are never split into parts, and the cut between a word and its neighbours is made in the middle of the space, not through the letters.

## 1.58.0
- New: paste a YouTube link in the YouTube Music search box. A playlist link opens the list, a video link plays the song.
- New: an opened YouTube playlist has a bar with Play, Shuffle, Download all and Save.
- New: Save a YouTube playlist to the new Saved tab. Choose "Link only" (the list is fetched live each time) or "All songs" (the track list is kept on your phone, so it still opens if the playlist goes private or you are offline). Long-press a saved list to rename, refresh, switch mode, share or remove it.
- New: import playlists from .m3u / .m3u8 files (plus button in Playlists) and export any playlist as an .m3u8 file (playlist menu).
- Fixed: when YouTube was slow, the player showed the placeholder instead of the cover. Cover downloads now retry, and a slow download is no longer remembered as a permanent failure.
- Fixed: the mini bar could show an old cover for the current song. The cover cache now notices when a song's cover changes.

## 1.57.5
- Fixed: the color mesh background was too bright on dark covers and turned white or grey parts of a cover into a muddy brown-grey. The brightness now follows how bright the cover really is, the background is darker with a little more color, and areas without color take the cover's main color instead.
- Fixed: three faint dots stayed behind at the end of the lyrics. The countdown dots now disappear the moment the last line starts and only ever show above a line that has words.
- Fixed: after the app had been closed for a while, opening the player could show the plain dark colors (dark play button, grey buttons) instead of the cover's colors. The player now finishes any cut-short background fade and repaints itself in the cover's colors once it is on screen and connected.

## 1.57.4
- Fixed: the visualizer ran ahead of the music, by up to a second. The player now measures how long the sound really takes to reach your speaker or headphones and the visualizer waits exactly that long, so it stays in step on any phone and with Bluetooth. Settings > Visualizer has a new Sync slider to nudge it by hand if it is still a little early or late.
- Fixed: the visualizer kept moving for a second after you paused and took a second or two to come back when you pressed play. It now follows the song position the player reports, so it stops, resumes and seeks exactly with the sound.
- Fixed: after seeking or changing song, the visualizer took more than a second to appear. It now starts right away and settles into the measured delay. While the app is open it also keeps listening in the background, so the visualizer is ready the moment you open the player.
- Improved: the color mesh background looked flat and muddy next to the blurred cover. The nine colors now keep their own place instead of melting into one, keep their saturation, and the darkest and lightest areas of the cover are pushed further apart, with a darker bottom.

## 1.57.3
- Fixed: the app kept offering the same update again and again. The 1.57.2 build reported itself as 1.57.1 inside the app, so it always looked outdated. The version inside the app is now 1.57.3, and a release build now stops with an error if the version in the app code and the version in build.gradle do not match.

## 1.57.2
- Fixed: the app crashed on startup on Android versions that do not support the regex flag used by the lyrics view.
- Fixed: long-pressing a song crashed because the “Select multiple” menu item used an invalid ordering value.

## 1.57.1
- Fixed: the app closed right after opening since 1.57.0. The selection feature was set up before the playlist list existed. Nothing else changed.

## 1.57.0
- New: pick several songs at once. Long-press a song and choose Select multiple, then tap more songs (or All). The bar on top has actions for all of them: Play next, Add to queue, Add or remove favorites, Add to playlist, Remove from this playlist, Share (YouTube links) and Delete from device (one system confirmation for all). Works in Songs, Favorites and inside a playlist. Back or the X leaves selection.
- Fixed: lyrics took very long to load after changing songs a few times. Lookups for songs you already skipped are now dropped instead of waiting in a queue, each lookup uses its own thread, and slow providers time out sooner (10 seconds).
- Fixed: backing vocals in brackets are now pulled out of the line wherever they are, not only at the end: "'Ducada ('ducada), no pai" shows the main text with ("'ducada") hanging under it. Commas and other punctuation next to the brackets no longer stop it, and curly quotes, ellipses and non-breaking spaces are handled.
- Fixed: Download all treated songs with the same title and artist as already on your phone, so extra versions of a song were skipped. Now only the exact same YouTube video counts as saved. If some songs only look like ones you have, you choose: download all, or only the new ones. Downloads on older Android versions no longer overwrite a file with the same name.

## 1.56.0
- New: smart playlists at the top of Playlists that fill themselves: Most played, Played this week, Recently added, Never played and Forgotten favorites (favorites you have not played for 90 days). They update on their own and cannot be edited.
- New: Keep playing in the background. The first time music plays, the app asks to run without battery limits, and Settings > Playback has a row for it (with a shortcut to Xiaomi's battery screen). Some phones close music apps after a while, which removed the notification and stopped the music.
- Fixed: Skip silence was too eager and could cut quiet parts of songs. It now only skips gaps of 0.7 seconds or more that are really silent, and keeps a short bit of the quiet around the cut.
- Fixed: speed changes sounded harsh. The speed is now changed on the audio track itself, so the sound is not restarted at every step of the glide.

## 1.55.0
- Improved: Download all now works as one background job for the whole playlist. It runs as a foreground service, so the system no longer stops it when you leave the app, and it carries on after the app is closed or the phone restarts.
- Improved: one notification for the whole playlist ("12 of 512 · song name") with a progress bar and Pause and Cancel buttons, instead of one notification per song. When it ends you get a summary with the number saved, skipped and failed, and a Retry failed button.
- Improved: songs that fail are tried again (up to 3 times), and if YouTube starts refusing several in a row the job waits a minute and goes on, instead of silently dropping the rest.
- Fixed: very long playlists (500+ songs) were cut short while loading the list. A few empty pages in a row no longer end the list, and the page limit is higher. The confirm dialog now shows how many songs were found.

## 1.54.0
- New: open YouTube links in StyrixPlayer. When someone sends you a youtu.be, youtube.com or music.youtube.com link, Android now offers StyrixPlayer next to YouTube. For a song you get Play now, Play next, Add to queue, Download to phone, or Open in YouTube. For a playlist you get Play all, Shuffle, Add all to queue, Download all, or Open in YouTube.
- New: Download all. Long-press a playlist or album on the YouTube tab, or long-press a song inside an opened playlist, and choose Download all. The app asks once, skips songs you already have, and queues the rest one after another.

## 1.53.0
- New: Share. Long-press a song on your phone and choose Share to send its YouTube link. The first time, the app searches YouTube and shows only videos with the same title and nearly the same length (it marks "same length"); you pick the right one once and it is remembered. Songs downloaded from the app already know their video. "Pick another YouTube match" fixes a wrong choice.
- New: Share for YouTube songs (long-press a song on the YouTube tab) and for YouTube playlists (long-press a playlist). Your own playlists can be shared too, as one link that opens their songs on YouTube (up to 50 songs; songs without a YouTube link yet are left out).
- Changed: backups now include the saved YouTube matches.

## 1.52.0
- Improved: color handling in Ambient mode. Dark or dusty covers (navy, deep blue-grey, muted purple) used to be read as black and white, so the whole player turned grey. They now get a gentle second look and their hue is lifted, so the player is tinted like the cover. Only truly black-and-white covers stay grey.

## 1.51.2
- Fixed: smooth speed changes now work for big jumps too (for example 0.8x to 1x), not only small steps. Moving the speed slider, tapping it or pressing reset all glide the same way, and dragging stays smooth because the speed follows your finger like a spring.

## 1.51.1
- Improved: smooth speed changes no longer feel linear. The speed now springs to the new value like a turntable: it leaves fast, swings a little past the target and settles, over about a second.

## 1.51.0
- New: Settings > Playback > No interruptions. Other apps and notifications can no longer pause or lower the music, and it plays over everything. It still pauses when the headphones it was playing on are taken out, and continues when the same headphones connect again within 15 minutes. It also pauses while the phone rings or is in a call (including WhatsApp and Telegram calls) and continues when the call ends. If you press play during a call, it stays on.
- New: Settings > Playback > Smooth speed changes (on by default). Changing the speed now glides to the new value over half a second instead of jumping. Dragging the slider still follows your finger at once.

## 1.50.3
- Fixed: the update dialog showed the same version heading twice and listed some versions twice when several updates were combined.

## 1.50.2
- Changed: About page redesigned. A smaller badge, the version in a pill, a Check for updates button, and the links in one rounded card with an icon on each row.

## 1.50.1
- Fixed: the About page and other full-screen pages no longer slide under the status bar.
- Changed: the About text now mentions the parametric equalizer and Android Auto.

## 1.50.0
- Changed: Settings is much shorter. Every section is closed at first; tap a heading to open it and the others close.
- Changed: listening stats page redesigned. Cards for total time, plays and songs, a 14-day chart with weekday letters where you can tap a bar to see its time, and a Most played list you can switch between songs, artists and albums, with a bar showing how each compares to the top one.
- Fixed: the stats title no longer sits under the status bar, and the selected period (Week, Month, Year, All time) is easy to see.

## 1.49.1
- Improved: the update dialog now shows the notes of every version you skipped, newest first, not only the latest one.
- Improved: the GitHub release notes now combine every changelog entry since the last published release, so versions that were never released are not lost.

## 1.49.0
- New: Settings > Playback > Skip silence. Cuts silent gaps inside tracks (live albums, podcasts, long intros). With crossfade on, fade timing can be slightly less exact.
- New: headset button actions. Settings > Playback lets you choose what double press, triple press and hold do on a wired or Bluetooth headset: next, previous, favorite, shuffle, repeat, forward 15 s, back 15 s or nothing. A single press still plays and pauses, with a short wait of 0.3 s so double presses can be told apart. Many headsets send hold to the voice assistant, so hold may not work on them.

## 1.48.0
- New: listening stats (Settings > Listening > Listening stats). Total time listened, number of plays, a bar chart of the last 14 days, and your top songs, artists and albums for the week, month, year or all time. A listen counts as a play after 30 seconds or half the song, like scrobbling services count.
- New: Settings > Listening has a switch to stop keeping the history, and a button to clear it. Everything stays on this phone.

## 1.47.0
- New: Settings > Library > Hidden folders. Pick folders to leave out of your library (call recordings, WhatsApp audio and so on). Each folder shows how many songs it holds.
- New: Settings > Library > Include voice notes and other audio, for audio files that are not marked as music. Ringtones, notification sounds and alarms always stay out.
- New: Settings > Library > Rescan library, to look for new and removed songs without leaving Settings.
- Changed: changing any library setting now rescans by itself when you go back to the songs.

## 1.46.0
- New: a much better equalizer. Ten filters with a graph: drag a dot up or down for its gain, or turn on "Move frequency too" to drag sideways. Pick a band to set its gain, frequency and width exactly, and there is a preamp. It runs inside the player's own audio, so it behaves the same on every phone and also works through crossfades.
- New: save your own profiles ("Save as…") next to the presets (Flat, Bass, Treble, Vocal, Rock, Pop, Electronic, Classical, Loudness).
- New: profiles per output. Press "Use this profile for this output" while your headphones, the car or the phone speaker are connected, and that profile is picked automatically the next time that output connects (switch: "Switch profile by output").
- Changed: bass boost and reverb are unchanged. Your old equalizer settings are not carried over.

## 1.45.0
- New: lyrics in Android Auto. While the car is connected, the current lyric line is shown as the song title (the real title and artist move to the line under it) and changes with the song. Songs need synced lyrics (the same ones the player shows; they are looked up the first time). Switch: Settings > Lyrics > Lyrics in the car.
- Fixed: in Android Auto some songs showed no cover (the ones whose cover is inside the file's tags). Covers now come through the app itself, for the song lists, albums, artists and the playing song.

## 1.44.0
- New: Android Auto. The player now shows up in the car's media list with a browse tree: Favorites, Playlists, Albums, Artists and All songs. Tapping a song plays the list starting at it, and voice requests ("play ...") search your library. The heart button and everything else work as on the phone. (On Android Auto, turn on developer mode and "Unknown sources" to see apps that are not from the Play Store.)

## 1.43.0
- Changed: new widget layout. Big cover on the left; title, artist and heart on the right; a wavy progress line that moves while playing, with elapsed and total time; shuffle, previous, a round play/pause in a light shade of the cover, next and repeat (shuffle and repeat light up when on); Lyrics and Queue buttons.
- Changed: the widget background now takes the cover's dominant color instead of a muddy average.
- Changed: widget buttons now talk straight to the running player, which is more reliable than before. When the app is closed they open it.

## 1.42.0
- New: home-screen widget. Cover, title and artist with previous, play/pause and next buttons. The background takes a dark shade of the cover. It also shows the last song when the app is closed; tapping it opens the player. Add it from your launcher's widget list (StyrixPlayer).

## 1.41.1
- Changed: the Telegram link on the About page now opens the channel.

## 1.41.0
- New: About page (Settings > About > StyrixPlayer). The app icon big, with its two rings slowly turning, the version, a few words about the app, and links to GitHub, the source and releases, Telegram and Styrics, plus a Check for updates button.

## 1.40.1
- Changed: volume normalization reacts much faster. A song that is about to play is measured before the rest of the library, and gets a quick estimate from 20 seconds of the song within about a second, so it no longer starts loud and then drops. The full measurement corrects it quietly afterwards.
- Changed: with Normalize volume on, the whole library is now measured in the background automatically.

## 1.40.0
- New: Normalize volume (Settings > Playback). Quiet and loud songs are brought to the same loudness, so you stop reaching for the volume button. Local songs are measured once in the background (the song playing and the next three first), then played with the right gain. Target loudness is a slider (-14 is the streaming standard). "Measure all songs" measures the whole library now. It also works through crossfades. YouTube streams are not changed. Off by default.

## 1.39.6
- Changed: crossfade now only fades at the natural end of a song, and skipping is instant again. New switch "Also fade when I skip" (off by default) brings the skip fade back.

## 1.39.5
- Fixed: when the next main line starts while a backing line "(...)" is still being sung (like Let It Happen, "(Try to get through it...)" under "Oh, but maybe I was ready"), the backing line used to fade and collapse while the next line slid over it. It now stays in place and lit until it is really over, and the next line waits below it. The same goes for a main line still being sung after the next one has started.

## 1.39.4
- Fixed: at the end of a song the fade repeated the last fraction of a second. The fading copy is now lined up with the real playback before it takes over.
- Changed: on a skip, the fading copy measures how late it starts and learns to compensate, so the old song continues without a hiccup.

## 1.39.3
- Fixed: the silence when skipping with crossfade on. The old song now keeps playing until the fading copy has taken over, and only then does the skip happen, so there is no gap. A skip can take a split second longer because of that.

## 1.39.2
- Changed: crossfade length is now a slider from Off to 12 seconds in half-second steps instead of a fixed list.
- Changed: the jump to the next song now happens after the main output is already silent, to remove the small pause at the start of a fade.
- New: Settings > Playback > Crossfade log, a short record of what the crossfade did. Send it if a pause is still there.

## 1.39.1
- Fixed: the tiny pause at the start of a crossfade. The fading-out song now starts silently half a second early, so the switch has no gap.
- Changed: the equalizer and reverb now also apply to the fading-out end.
- New: crossfade also works when you skip. If you skipped after listening to a song for at least 3 seconds, it fades out while the next one fades in. Skipping again during a fade lets the fade finish; a song you only played for a moment is skipped normally.

## 1.39.0
- New: Crossfade (Settings > Playback). Pick Off or 2 to 12 seconds. The end of a song fades out while the next one fades in. Off keeps normal gapless playback. It skips itself for very short songs, repeat-one, live streams, and when you seek or change the queue near the end. The fading-out end does not get the equalizer or reverb.

## 1.38.3
- Fixed: backing vocals written inside a line, like "Promise I'll be kind, but I won't stop until that boy is mine (no)" or "... (It's gonna feel so good)", now also hang under the line. Such a line is cut into the main part and the "(...)" part; word timing goes with each part, and lines with only line timing get an estimated time for the backing part. (1.38.0 to 1.38.2 only handled lines that were entirely in brackets.)

## 1.38.2
- Changed: backing lines "(like this)" now take no room at all until their time. They slide open under the main line and fade in while sung, the lines below move down to make room, and when the line is over the slot closes again. While you scroll through the lyrics yourself they are all open so you can read them.

## 1.38.1
- New: when several backing lines "(like this)" follow one main line, they now share one spot under it and cross-fade into each other as their times come, instead of stacking up and pushing the lyrics apart. If those lines are crumbled together (stamped less than 1.2 s apart) nothing is shown under the line.
- New: lyrics editor > "Fix bunched lines". Finds runs of 3+ lines stamped less than 1.5 s apart (a source that crumbled the end of the song) and spreads them evenly, by text length, up to the next real line or the end of the song. Lines with word timing are left alone.

## 1.38.0
- New: backing vocals. A lyric line that is entirely in brackets, like "(It's gonna feel so good)", now shows small and hangs right under the line it follows. The main line stays in focus while it is sung; the backing line sits there dimmed and lights up at its own time. Backing lines after an instrumental gap (or more than 12 s after a line) stand on their own as small lines.

## 1.37.1
- Fixed: the keyboard covered the lyrics text in the lyrics editor. The text box now sits above the keyboard, and the Import / Sync buttons and the hint fold away while you type to give it room.

## 1.37.0
- New: lyrics sync remembers how you split words into parts. Split a word once ("a|ni|ma|ted") and the same word in every other line (a repeated chorus) is split the same way, with its own timing slot ready. Advanced > "Copy my splits to repeated words" does it on demand for splits you made earlier.

## 1.36.2
- Changed: smoother Songs page. Switching between Songs and Albums / Artists / Folders now slides and fades (Shuffle and Sort fade out instead of vanishing), and the rows animate in one by one, also when you open or close a group or a playlist.
- Removed: the leftover "Liquid glass" setting and its code from the abandoned 1.34.0 build.

## 1.36.1
- Changed: the Songs / Albums / Artists / Folders chips share the full width evenly.
- Fixed: a stray fade line across the middle of the Albums / Artists / Folders list (the Songs list's top fade was showing there); the group list now has its own fade under the chips.

## 1.36.0
- Changed: playlists open inside the Playlists page instead of a separate screen, so the mini player and the cover colours stay there. Play / Shuffle at the top, long-press a song for the usual menu (including Remove from this playlist), the top-right menu renames or deletes the playlist, Back returns to the list.
- Changed: the Songs / Albums / Artists / Folders chips look like the rest of the app (soft fill, tonal when selected, follow the cover colour).

## 1.35.1
- Changed: Albums, Artists and Folders now live on the Songs page as chips (Songs / Albums / Artists / Folders) instead of a separate screen, so the mini player and the cover colours work there. A tapped group shows its songs with the normal Shuffle / Sort buttons; Back returns to the list. The search box filters the groups too. Removed: the "Albums, artists, folders" menu item and its screen. Fixed: orange row highlight.

## 1.35.0
- New: **Albums, Artists and Folders** for the songs on your phone. Songs page > menu (top right) > "Albums, artists, folders". Pick a group to see its songs with Play and Shuffle; the song menu works there too.

## 1.34.0
- New: **artist pages**. Tap an artist in search to see their page in sections: Top songs, Albums, Singles, Videos, Playlists and Fans might also like (artists open too).
- New: **search filters**. Chips under the search box: All, Songs, Videos, Albums, Artists, Playlists.

## 1.33.0
- New (owner only): **review in the app**. The Styrics admin page has a "Preview in app" button (and "Review in the app" for everything pending). It opens StyrixPlayer on a review screen that finds the song on YouTube Music, plays the version closest in length, shows the lyrics synced to it, and has Approve / Reject / Skip. "Other version" tries the next search result and "Paste link" plays a specific YouTube video. Needs the publish key (asked once if it isn't saved yet).

## 1.32.0
- New: **Publish to Styrics**, for the owner only. It sends the lyrics in the editor (plain, line-timed or word-timed) to your Styrics API with your publish key, and Styrics then serves that version first for that song and length. The button is hidden for everyone until the key is entered (long-press the "Edit lyrics" title); long-press the button to change the key. Users cannot add to the lyrics database.
- Styrics (server): new owner-only `POST /api/publish`, protected by a key (stored as a Cloudflare secret, compared in constant time), size limits, one published version per song and length (a new one replaces the old).

## 1.31.2
- Cover animation: the 1.31.1 landing tweak is replaced by a gentler curve. When closing, the small cover keeps up with the card as it lands on the mini player instead of landing early.

## 1.31.1
- Fixed: when closing the player with lyrics open, the small cover hovered a few pixels above the mini player's cover for a moment and then jumped. It now lands exactly on the mini player's cover.

## 1.31.0
- New: **Styrics**, our own lyrics service (styrics.pages.dev), as a lyrics source. It shows up in the lyrics menu next to the other sources, and the automatic mode now asks it first where it used to ask LRCLIB (and falls back to LRCLIB directly if Styrics can't be reached). It keeps its own cache, so repeat lookups are fast. Word-timed lyrics will come through it later.

## 1.30.3
- Fixed: the Equalizer and Reverb dialog used old theme colors (red switch, red chips and sliders) instead of the cover colors. Sliders, the switch and the presets now follow the live colors.
- Fixed: the long-press menu now opens at the row you pressed, next to your finger, and flips above when there is no room below.

## 1.30.2
- Fixed: the long-press menu on a song ("Play next", "Add to queue", ...) ran off the right edge of the screen and could be cut at the bottom. It now always sits fully on screen, just inside the row's right edge, and opens above the row when there is no room below.

## 1.30.1
- Changed: the reverb is now a full studio-style reverb with six controls: Wet, Stereo width, High freq damping, Room size, Pre-delay (0-250 ms) and Low freq cut (20-1000 Hz). It is about twice as strong as before, and Room size now changes the size of the room itself, up to a huge hall with a tail of several seconds.

## 1.30.0
- New: **Reverb** for all your music, in the Equalizer dialog: Amount (0 = off) and Room size. It is built into the app's own audio path, so it sounds the same on every phone and works on local, downloaded and streamed songs.

## 1.29.0
- New: **Equalizer** for all your music (local, downloaded and streamed). Open the player's quick settings (the sliders icon, top right) and tap Equalizer: on/off switch, presets (Flat, Bass, Treble, Vocal, Rock, Pop, Electronic, Classical), one slider per band and a bass boost. Settings are saved and come back after a restart.

## 1.28.0
- New: search suggestions. While you type in the YouTube search box, a list of guesses (from YouTube Music) drops down; tap one to search it. With an empty box it shows your last 8 searches.

## 1.27.8
- Fixed: the small cover dipped down and jumped back up near the mini player when opening or closing the player. It now follows one smooth path from the mini player's cover to its place beside the title.

## 1.27.7
- Fixed: the small cover snagged (a change of speed) in the middle of opening and closing the player. Its path now blends smoothly with no hard switch.

## 1.27.6
- Fixed: the small cover now moves smoothly for the whole open and close, instead of waiting at the mini player and then snapping into place (or dropping fast and then sitting still while the player closes).

## 1.27.5
- Fixed: when closing the player with the lyrics on, the small cover slid below the mini player and sat on the bottom bar. It now stops exactly on the mini player's cover.

## 1.27.4
- Fixed: the small cover flew down far ahead of the player when it was closed with the lyrics on. It now rides down with the player and only glides into the mini player's cover at the very end.

## 1.27.3
- Fixed: closing (or opening) the player while the lyrics or the video are on now moves the small cover next to the title down into the mini player, the same way the big cover does. Before, it just disappeared.

## 1.27.2
- Fixed: the **VIDEO** pill now also shows in YouTube Home, Liked songs, playlists and queues. Those lists don't carry a "Video" label, so the app now reads the video type YouTube attaches to each item.

## 1.27.1
- Fixed: opening the lyrics and then closing the player before the animation finished left the lyrics drawn on top of the cover. The player now settles to the right state the moment it starts to close or open.
- Changed: the small cover next to the title now also shrinks and fades when the lyrics close, and it is used in video mode too. The big cover under the video is gone, so the space goes to the lyrics.
- Fixed: Songs tab colours (tag text such as "Slowed", and the Shuffle all button) could differ from row to row. They now always follow the live theme.
- New: songs saved from a video show a small **VIDEO** pill under their duration in the Songs list.

## 1.27.0
- New: YouTube search shows the best match as a **Top result** card at the top (cover, title, artist, Play button). Artists, albums and playlists come next, then the rest of the songs.
- New: a small **VIDEO** pill on results that are music videos or uploads, so you can tell them from audio tracks.

## 1.26.4
- Fixed: the lyrics options (hold the lyrics area or the lyrics button) did nothing for a streamed YouTube Music song. The sheet now opens, so you can see what each source has and pick another one.
- Changed: "Edit metadata" is greyed out for a streamed song, since there is no file to edit. It works again once the song is saved on the phone.
- Fixed: a song you download from YouTube Music did not show in the Songs tab until you restarted the app. It now appears as soon as the download finishes, and the Songs tab refreshes when you open it.

## 1.26.3
- Fixed: YouTube search did not show the Top result (for example the official "Blinding Lights" video) or the original song. The app asked YouTube Music in a way that returned a reduced result page. Search now asks the way a plain browser does, so you get the same results as YouTube Music itself. Search no longer uses your sign-in.

## 1.26.2
- Fixed: in YouTube search "The Weeknd - Blinding Lights (Extended Version)" showed as the title "The Weeknd" by "Extended Version". The artist and title are no longer swapped.

## 1.26.1
- Changed: YouTube search now follows YouTube Music's own "All" results. The big "Top result" comes first, then the songs and videos in YouTube's order, then the longer lists. We stopped re-ordering them ourselves. Videos are cleaned up to look like songs, and a title like "Artist - Song (Official Video)" shows as "Song" by "Artist".

## 1.26.0
- New: **Advanced** in the lyrics editor's word timing. It opens a popup with three things: split a word into parts, auto-split long words, and join parts back.
- New: splitting a word. Pick the word, then tap between its letters to cut it ("ani|mated"). Each part gets its own tap and its own time, and in the lyrics view each part pops on its own, so a long word animates in pieces. "Suggest" fills in a cut for you. The same is in a line's menu ("Split a word into parts").
- New: Auto-split long words cuts every long word in the song by a simple English rule. Words that were already timed keep working: the new parts get a time between the word and the next one.
- Fixed: reopening a lyrics file in the editor no longer glues the parts of a split word back together.

## 1.25.4
- Fixed: in YouTube search the video you were looking for (for example "Young - Vacations") was at the very bottom, behind about twenty songs that also contain your words. A result whose title is made of just your words now comes first.

## 1.25.3
- Fixed: after restoring a backup, "Lyrics files next to songs" showed as on although the new app had no all-files access. It is now off after a restore, and the switch always follows the real permission (it turns itself off if access is missing).
- Changed: when you change a song's title in the tag editor and "Lyrics files next to songs" is on, the audio file and its .lrc/.txt are renamed to the new title too, so they keep matching. The song keeps its place in playlists and favorites.
- Changed: if no lyrics file has the audio file's name, a file named after the song's title (or "Artist - Title") is used.

## 1.25.2
- Fixed: YouTube search missed anything that is not an "official song" (lyric videos, music videos, live clips). Search now also looks through videos and puts them in the list, so what you see on YouTube is there.
- Changed: video results are cleaned up so they look like songs: "Young - Vacations (Official Lyric Video)" from the channel VACATIONS shows as "Young" by "VACATIONS". A video that is the same song as one already in the list is not shown twice. Results that contain every word you typed come first.

## 1.25.1
- Fixed: a crash ("View not attached to window manager") after the update dialog finished downloading, when the screen was already gone.

## 1.25.0
- Changed: StyrixPlayer now has its own app id, `hamo.styrix.player`, and is signed with a new key. It installs next to the old app instead of over it. To bring everything across: in the old app open Settings > Backup > Back up (1.24.5 or newer), install this version, then Settings > Backup > Restore and pick the file. Your playlists, liked songs, lyrics, settings and YouTube login come with you. Then you can remove the old app.
- Changed: releases are now built, signed and published automatically on GitHub.

## 1.24.5
- New: Settings > Backup. "Back up" saves your playlists, liked songs, lyrics you saved, per-song settings, app settings, your own cover photos and the YouTube login to one .zip file. "Restore" puts it back, then restarts the app. The file holds your YouTube login, so keep it private. When you are signed in to YouTube, a warning dialog says so before saving and lets you include the login or leave it out.

## 1.24.4
- New: press the download button again while a song is downloading to cancel it. The button shows a cross inside the progress ring, the media notification's download button turns into "Cancel download", and the download's own notification has a Cancel button. A cancelled download leaves no half file behind.
- Fixed: a one-line "this is instrumental" note sent as lyrics (QQ Music's "此歌曲为没有填词的纯音乐，请您欣赏" and similar) is now treated as an instrumental song instead of being shown as lyrics. The Source tab shows these as "Instrumental".

- New: lyrics files next to songs. Turn on Settings > Playback > "Lyrics files next to songs" (it asks for all-files access), then a file with the same name as the song in the same folder is used first: myMusic.m4a and myMusic.lrc (or .txt for plain text). It also shows up as "Local file" in the lyrics Source tab.
- Changed: the lyrics Source tab remembers what it found for each song (for 14 days), so reopening it is instant. Press Search again to check the sources again. Failed lookups are never remembered.

## 1.24.3
- Changed: in the lyrics Source tab, "Search again" no longer closes the sheet. It checks every source again, then switches to the best result by itself: word by word if any source has it, otherwise line by line, otherwise text only. Tapping a source also keeps the sheet open now.
- Fixed: the "every song" switch used the wrong colours; it follows the cover's accent now.
- Changed: a slow source no longer holds the list up: a source stops trying more title variants after 10 s, and after a fresh search the best word-by-word result is picked after 6 s without waiting for the slowest source. A source that times out shows "Too slow" instead of "Couldn't reach". LyricsPlus keeps its long wait (25 s) because its server is slow but usually answers.

## 1.24.2
- Changed: the lyrics Source tab now checks every source live for the current song. Each one shows Word by word, Line by line, Text only, or greys out when it has nothing or can't be reached. Tap one that has lyrics to switch to it instantly, with no new search. The one showing now is marked. A switch makes the chosen source the default for every song. Automatic is at the top.
- Changed: new look for the lyrics sheet (soft gradient, segmented tabs, glowing offset card).

## 1.24.1
- Changed: the lyrics menu is now a bottom sheet with three tabs. Sync shows the current offset big with -0.5 / -0.1 / +0.1 / +0.5 buttons and Reset. Source lists every lyrics source with short names and a mark on the one in use (tap one to switch). Edit opens the lyrics editor. "Search again" is under Source.
- Added Arabic / Kurdish / Turkish translations for the new menu.

## 1.24.0
- New: Video to audio. Menu (three dots) > Video to audio, or share any video to StyrixPlayer. You name the song (the title starts from the video's name), pick a cover (a frame from the video, or any image) and can use only part of the video. The sound is copied as it is when it is already AAC, otherwise converted to AAC. The song is saved as .m4a in Music/StyrixPlayer with the title, artist and cover inside the file, and appears in your library.
- Changed: while the lyrics are open, the cover now shrinks into a small picture to the left of the title and artist instead of disappearing.

## 1.23.8
- Fixed: Chinese, Japanese and Korean lyrics (word-synced from Kugou) were treated as one giant word, so the word swell and the timing smoothing covered the whole line. Every character now counts as its own word.
- Added Arabic / Kurdish / Turkish translations for the new lyrics source names.

## 1.23.7
- New: lyrics providers for NetEase, Kugou and QQ Music, with individual source selection and automatic fallback.
- Improved: lyric search matching checks song title and artist instead of blindly accepting the first result, reducing unrelated matches and remixes.
- Improved: provider failures and empty lyric responses are handled so the next source can be tried.
- New: Kugou KRC lyrics are decoded and converted while preserving word-level timing.

## 1.23.6
- New: the "Most played part" graph above the seek bar now shows YouTube's own "Most replayed" graph for songs that have one. Songs without one keep your own listening graph.
- Changed: the visualizer now reaches down to 20 Hz (was 45 Hz), so the deep bass has its own bars. The frequency range slider starts at 20 Hz.

## 1.23.5
- Fixed: the first letter of a line (for example the C in "Courtney") was cut off while its word swelled. A swelling word now stays inside the line.

## 1.23.4
- Fixed: a held word (a long note on one syllable) made the word highlight crawl for seconds and then jump to the next word. The highlight now sweeps in a time that fits the word, waits, and carries on from where it stopped.
- Changed: the word swell is now eased (smooth in and out) instead of a straight line.
- New: in lyrics timed per syllable, the syllable being sung swells a little more inside the swelling word.

## 1.23.3
- Fixed: lyrics whose words are split into syllables (some only a few milliseconds long) made the word highlight jump through the first part and finish early. Syllable timing is now smoothed inside each word.
- New: the word being sung swells slightly (about 7%) and settles back as the next word starts.

## 1.23.2
- Changed: the lyrics word-sync screen has a cleaner look. Bigger current-line card, only the playing line is highlighted, larger lyric text, and the player controls sit together in one rounded panel with a bigger Tap button.

## 1.23.1
- Changed: the visualizer reacted far too much on loud songs. It is now calmer by default.
- New: Settings > Playback > Visualizer style. Choose bars or a smooth line, set sensitivity and smoothness, and pick the frequency range so you can hide the part that jumps most with voices. A live preview shows the result.

## 1.23.0
- New: audio visualizer. Settings > Playback > Audio visualizer shows bars above the seek bar that dance to the music. Works for phone songs and YouTube and needs no extra permission.

## 1.22.2
- Fixed: the Settings switches all showed "off" after changing language or the device theme.
- Fixed: after changing language or the device theme the tab bar and the page could disagree (YouTube selected, Songs shown).
- Fixed: the playing song's row could keep the previous song's colour.
- Tapping the song that is playing now opens the player instead of restarting it.
- Swipe the mini player sideways or down to close it and stop playback.
- Mini player: song progress is now a ring around the play button instead of a bar.
- The mini player now floats over the lists instead of having its own dark strip; the lists scroll underneath it.
- Closing the player from the lyrics tab: the mini player slides in with its cover instead of popping up at the end.

## 1.22.1
- Media notification and lock screen: heart button (likes the song on YouTube Music, or adds a phone song to Favorites) and a download button for streamed songs.
- The notification badge is now the StyrixPlayer note-and-ring icon instead of the default.

## 1.22.0
- Choose your app icon: Settings > Appearance > App icon. New Kurdistan icon (flag-colour rings, 21-ray sun).
- Two more icons: Christmas and Chrome.
- Every icon has its own Android 13 themed version.

## 1.21.5
- New app icon: a wavy sound ring with a note, with an Android 13 themed (single colour) version.

## 1.21.4
- Smoother seek bar: the thumb follows playback every frame instead of jumping twice a second.
- Pressing download no longer makes the app feel heavy (the lookup runs at low priority).

## 1.21.3
- "Slowed" / "Sped up" tag now sits in the top bar next to the speed, not as a chip under the title.
- Add to playlist: new look.

## 1.21.2
- The speed panel is a real blur of the cover everywhere (also over lyrics and video).

## 1.21.0 – 1.21.1
- Wavy seek bar: the played part rolls while music plays and goes flat on pause.
- Round wavy progress ring on the download button, then it turns into "add to playlist".
- One download queue for songs, audio and video. Fixed the notification that stayed on "Downloading 100%".
- Songs already on your phone no longer look anything up online (video, lyrics "not found").
- Cover scales in instead of fading. Lyrics under the video have room for three lines.
- Lyrics long-press menu works for streamed songs. Lyrics colours follow the cover.
- Tighter player spacing: the buttons sit higher.

## 1.20.0
- YouTube video download with quality choice (up to 1080p, saved in Movies/StyrixPlayer).
- Download page, Playlists, Edit metadata and Edit lyrics got the bold new headers. Dialog titles are bold.

## 1.19.x
- Colourful redesign: player, Songs / YouTube lists, Settings, Queue, dialogs and menus.
- Video mode: video edge to edge on top, cover card below when there are no lyrics.
- Version now comes from `AppInfo.java` only (build.gradle reads it).
- Fixes: cover pop at the end of the open animation, notification dying after a minute paused,
  blurred cover with no cover behind it, dialog button colours, search bar jump, Queue not recolouring.

## 1.18.x and older
- See PROJECT_INFO.md (developer notes). Updater, translations, frosted speed panel, lyrics sources.
