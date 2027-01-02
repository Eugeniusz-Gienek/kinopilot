Changelog
---------

Kinopilot 1.8.0
---------------
Music videos without what isn't music: the talking before the song, the credits after it. "Beginning and end" in a video's menu, on the remote or in the built-in player, shows the whole video as the wave of its sound, with two handles for where the music begins and ends. Kinopilot suggests both where it's quiet, and you can listen to them right there. From then on the video is played like that, and the next one follows.

If you like, Kinopilot asks SponsorBlock for music videos, where people have marked that for many of them. It's off until you switch it on in the settings. Only the first characters of a scrambled video number are sent, so SponsorBlock doesn't learn which video it is. If Kodi doesn't know a video's link, it can be found on YouTube by band, song and length; that has a switch of its own. A link that Kodi knows always comes first. Bands that have another name by now are found, too, and if it isn't clear which video it is, you choose it from a list: then the band's other videos are found by themselves.

What's known stays on the phone, so it's there without the internet, too, and whatever happens to SponsorBlock. "Skipped in music videos", in the settings and in the menu of the music videos, lists all of them with what's skipped in each, and asks about all new ones or all of them again, also in the background. What you've set by hand goes along when the settings are exported.

It works in the built-in player, and on any Kodi as long as Kinopilot is connected to it, without an add-on. Your videos and Kodi's settings stay as they are. Who goes into such a part by hand sees it, and a video can be set to always play from beginning to end.

With the YouTube Cast Receiver add-on (0.15.0 or newer), Kodi can also do it by itself, with any remote and with the phone switched off. "Save on Kodi" on that page puts a small text file (.edl) next to each music video with something to skip, and from then on changes go there by themselves. With several phones the newer one counts, and what somebody has set by hand counts for more than what SponsorBlock says. "Remove from Kodi" takes the files away again.

Also: when Wi-Fi is away for a moment, the notification with Kodi's controls stays and goes on afterwards.

Kinopilot 1.7.0
---------------
The phone as Kodi's touchpad: a new button at the top of the remote puts a touchpad in its place, with a left and a right mouse button below, and Back, Home, Kodi's menu and Info above it. One finger moves the pointer and a tap clicks. Holding opens the menu of what's under the pointer, two fingers scroll (with a swing it rolls on) or click with the right button, three fingers go back, or to the home screen when they move up. Only the buttons vibrate. How fast the pointer and scrolling are can be set right on the touchpad, and tried at once.

It works with any Kodi, without an add-on. Where Live view is set up with the VNC server add-on, it's a real mouse, so dragging and clicking on the progress bar work, too. If Kodi doesn't let a pointer in, Kinopilot says which of its settings is off and can switch it on after asking.

Also fixed: the headphones at the top of the remote couldn't be seen in the light theme.

Kinopilot 1.6.1
---------------
The switch between Kodi and the phone in the top bar takes along what's playing: when the phone plays something and you switch to Kodi, Kinopilot asks whether it should go on there, from the same spot. If Kodi is playing something else, it says so in the same question. You can also leave it on the phone and only have the next ones play on Kodi. This works in the player and in the lists, where music plays in the background.

If Kodi can't take what the phone plays, the phone goes on with it or you can try again. Until now it just stayed paused.

Kinopilot 1.6.0
---------------
A waveform instead of the plain slider in the built-in player, for videos and music: you see where a song gets loud and where it's quiet. It's made on the phone while something plays, only when the player has enough loaded, and kept for the next time. Not over mobile data, because the file is read once more for it. If you like the line better, there's a switch in the player and in the settings.

4K and HDR videos have a mark on their picture in all the lists, as far as Kodi's library knows them. When taps play on the phone or tablet and it has no hardware decoder for a video, the mark is orange and has a warning sign (videos in Full HD get one then, too), and the video's technical details say it in words. Small videos like DVDs play well in software, so there's no warning on them.

Also fixed: a video opened right after closing another one could play without its picture. And the weather page showed °C next to numbers in °F, and a dew point of 0° when the weather add-on hadn't given any.

Kinopilot 1.5.1
---------------
Band names in lists of videos and music can have the size and colour you like: "Band names: size and colour" in the list's menu when it's sorted by artist, also in the settings. The list follows while you try.

A video in the built-in player when you go to another app or the screen locks: one setting for both now. Picture in picture or a pause, picture in picture or its sound going on, or its sound in any case. What was set for the locked screen before stays.

Videos saved with YouTube Cast Receiver show up in their folder by themselves, also when they were saved from a browser or the TV. And the saving queue says when the login for YouTube Premium's sound doesn't work any more.

Kinopilot 1.5.0
---------------
Videos that Kodi leaves out of its library: when Kodi doesn't add a video, Kinopilot now opens a page with what gets it in. For music videos with names like "Band - Song" there's a free add-on, Music Videos by File Name; Kinopilot walks you through installing it on any Kodi and uses it for that folder after asking. Or it writes an .nfo file for you, and can have Kodi read it. Updating the library from a folder also says how many of its videos were left out. Videos that aren't in the library have a small mark in the lists (can be turned off in the settings).

Wide view: lists of videos with big pictures, one per row, two when the phone lies on its side, or three if you like. Files, playlists and music videos have it in the toolbar's View menu.

Playlists take any video now, not only those in Kodi's library; the others are remembered on the phone. Selected files have a menu with Queue, Play, Add to playlist and Remove.

Sorted by artist, a song with guests or several artists can be listed under each of them (off by default, in the settings).

Long lists are a lot faster: turning the phone with hundreds of videos on the screen took seconds, now it's quick and Kodi isn't asked for all of them again. Pictures take less of the phone's memory, and most of that is given back when you leave the app.

Also fixed: the built-in player could switch to the phone's language after turning, and an add-on's page didn't open on the TV while Kodi was showing a dialog.

Kinopilot 1.4.0
---------------
Built-in player: on phones with a 4K screen, 4K videos in full screen are shown in real 4K (Android normally runs such screens at a lower resolution, also for videos). Black bars that are a part of the video are cut off, and the player remembers that for each video. Two fingers zoom, a button fills the screen, holding the picture plays it at double speed. The full screen button lays a wide video on its side however you hold the phone, and another button turns it.

If Bluetooth headphones are late, the sound delay can be set for each of them, right while the video plays. The player shows whether the phone decodes a video in hardware or in software, the technical details, and the phone's temperature, with a warning when it gets too hot. 4K, black bars and the temperature can be switched off in the settings.

It also has decoders of its own now, for what the phone can't play: DTS, AC-3 and TrueHD sound, H.264 in 4:4:4 or 10 bits, MPEG-2, VC-1 and other old formats. They're used only when the phone has nothing for it. Kodi's sound on the phone uses them too when it plays along with the TV. The price is a bigger app, about 15 MB more.

YouTube casts: with the YouTube Cast Receiver add-on on Kodi, a button on the remote saves the video that's being cast to your music video library. The saving queue shows what's being saved and what waits; you can change the order, stop a save, and open a finished video's info to check or correct it.

Also new: the toolbar shows how far Kodi is with a library update, Files has Refresh in the menu and keeps your place in the list, and when Kodi doesn't add a file to its library, Kinopilot says which file and why.

Kinopilot 1.3.2
---------------
Haptic feedback: all the remote's buttons give a short vibration when pressed, so you can feel them while looking at the TV. Until now only the direction pad did, and it was off by default. It's on now, also if it was off before; "Vibrate on touch" in the settings turns it off everywhere, in Live view and the A–Z strip too.

Weather: no more "Busy°C" while Kodi fetches the forecast, the previous one stays until the new one is there. Changing the location or the provider now waits until Kodi has finished fetching, so the new weather really shows up, and a short connection problem no longer leaves Kodi without its weather add-on. After switching to another Kodi, the weather of the previous one is gone.

Kinopilot 1.3.1
---------------
About this Kodi: a page in the side menu with everything Kodi tells about itself and its machine, from its version and skin to temperatures, memory, storage, network, library and the connection. Like the other menu items, it can be hidden in the settings.

Send text: Cancel and Back now also close Kodi's keyboard, on the remote screen and in Add-ons, so it's no longer left open on the TV. Sorting movies and TV shows by last played works. Also fixed: in the built-in player, closing a video could pause the next one.

Kinopilot 1.3.0
---------------
Kodi's sound on the phone: listen to what Kodi plays on the phone instead of the TV, from the headphones in the remote's toolbar or the now playing panel. Kinopilot picks the way that works by itself: through a Snapserver on Kodi's machine (LibreELEC's add-on, set up with one press on the TV), or the phone plays along while Kodi is muted. Lip sync is set by itself and can be fine-tuned. On LibreELEC two quirks can keep Snapserver's sound from the phone; Kinopilot explains them and gives one command to paste over SSH that fixes both for good.

Live view: Kodi's screen on the phone, used as a touchpad (tap to click, two fingers to right-click or scroll, pinch to zoom), with a keyboard and a Back button. It finds the screen by itself, and when Kodi doesn't share it, says what to do on that system, including a VNC Server add-on for LibreELEC.

Built-in player: Kodi's files and library play on the phone too, with subtitles, audio tracks and speed, music in the background and on the lock screen, and playback moves between Kodi and the phone where it was. It's laid out like phones' video apps: double tap to jump 15 seconds, drag down for picture in picture, turn sideways for full screen. A switch in the top bar of the media screens says where taps play, Kodi or this phone.

Also fixed: the now playing panel no longer keeps showing a video after it stopped.

Kinopilot 1.2.0
---------------
Lists sorted by artist (Files, Music, Music videos) show band names between the groups now, pinned on top while scrolling; the band comes from the tags, and for files without tags from names like "Band - Song" (also "Band- Song"). It can be turned off in the settings.

The Music lists got the tools Files has: sort, filter, the A–Z strip and list style. Albums, artists and songs can be edited in Kodi's library (info and artwork), and the library can be updated or cleaned from the Music, Movies and TV shows lists.

Pictures in lists: select files and give them all one picture, copy one from another file or folder, or save them to the phone. Kodi's library gets them too, so Kodi shows them as well (a setting, on by default, plus a button for the ones set before). Longer jobs show their progress, and there's a list of the files Kodi's library couldn't take and why (usually no tags), with a way to fix them and try again.

Also new: optionally ask before playing anything. Fixed: a song's menu in an album's screen didn't play or queue that song.

Kinopilot 1.1.0
---------------
Sharing a link that needs a Kodi add-on Kodi doesn't have yet (YouTube for example) now lets Kodi ask on the TV to install it, and the link waits on the remote screen until it's set up. Easier on Kodi's remote connection, which helps against freezes. Files no longer spins forever when it's the start screen.

Kinopilot 1.0.0
---------------
First release of Kinopilot, based on Kore. See the README for what's different.

Kore's own history follows.

Version 3.1.0
-------------
Minor update, primarily aimed at ensuring Kore remains up to date with the latest Android versions, while also addressing a few bugs along the way.

Version 3.0.0
-------------
Major changes in this version, bringing Kore up to date with the current Android platform (well, except for migrating to Kotlin, which to be honest wouldn't bring that much benefits, given that only replacing the syntax without taking advantage of the newer facilities provided by Kotlin/Android wouldn't bring major benefits).
Anyway, the major changes since the last version are:
- Migrate to Android's Material 3 UI guidelines, namely:
  - Review themes and colors, adding support for light and dark modes based on the device's settings
  - Add support for dynamic colors, which change depending on the user's wallpaper (on Android 12+)
  - Use images with round corners and update buttons, text boxes, etc to current standards
- Update media notifications and integrate them with Android's Media Session. 
  Note: if the media notification disappears after a few minutes, even though something is playing on Kodi, that's caused by the some aggressive battery optimization settings which forcefully stop the notification. This happens with some manufaturers that don't follow Android's guidelines, in a futile and artificial attempt to extent the battery life (Xiaomi, OnePlus, Samsung, etc), and the solution is to not restrict Kore's battery usage (the way to do it depends on the specific device, more info can be obtained at https://dontkillmyapp.com/)
- Redesign most of Kore's screens, the major changes being:
  - The Remote screen, adding the current playback state and better media controls allow for more control of what's playing
  - The Now Playing panel, adding the current playback state and media control buttons
  - The Movies, TV Shows, Music and Addons information screens, doing a complete redesign, particularly on the button actions section. The IMDb link has been removed as it was seldom broken and replaced with a generic Google search, where appropriate.
    Note, the "Play locally" function is now called "Stream", which is more appropriate and concise
  - The Artist details screen, to show the artist albums beneath its general information
  - Review all icons, updating them to current ones
  - Improve showing the connection status (connecting, not connected or connected) on the various screens
  - Make top app bar collapsable, and on the remote screen allow the background image to use up all the screen
- Improve the screen transitions
- Fix access to media storage in current Android versions
- General code cleaning, remove deprecated code and update current library versions
- Lots of other small bug fixes


Version 2.5.3
-------------
- Add support for SendToKodi
- Add support for sharing from Twitch
- Allow to disable direct share on a per host basis
- Bug fixes, specifically issues with thumbnails on Kodi Matrix and errors that prevented downloading files from Kodi

Version 2.5.1
-------------
- Add support for sharing from Arte video (The European Culture Channel) to Kodi
- Add support for sharing from Amazon Prime Videos
- Fix download of media files
- Support local play of items in the "Files" section
- Various improvments and bug fixes: Fix "Play from here" in the "Files" section, refresh of playlists in the remote, sharing local filenames with spaces in the name, support for self-signed certificates, remember last used tab, etc.

Version 2.5.0
-------------
- Include search option in PVR section
- Allow sorting PVR recordings and optionally hiding watched items
- Added support for sharing local files to Kodi, either by going into the side menu option "Local Files", or by choosing Kore as the share target (when accessing the file, for instance via a file browser)
- Allow changing Kore's language in Settings
- Add support to sharing from Soundcloud to Kodi
- New sort option for albums, movies and tv shows: by year
- Added new color themes (Sunrise and Sunset) and tweaked the others
- Scroll titles, when these are too long to fit (in the Now Playing and Info screens)
- Kore now shows all the available playlists, even when nothing's playing
- Update notifications to use the default Android style
- Movie ratings added to movie list
- New translations (Korean, Slovak)
- Bug fixes and UI tweaks

Version 2.4.7
-------------
- Improved addons list
- Enable direct sharing of a URL to a specific host
- Bug fixes and UI tweaks

Version 2.4.4
-------------
- Enable playing movies locally on device
- Add new setting to use skip steps instead of seeking in the notification
- Improve sharing from youtube
- Bug fixes and UI tweaks

Version 2.3.3
-------------
- Fixes for Android Oreo
- Make control pad scalable on smaller devices
- Improve showing text with markup codes on the Now Playing and PVR sections
- Handle playlists shared from YouTube app
- Option to use volume hardware keys anywhere inside Kore
- Bug fixes

Version 2.3.2
-------------
- New slide up panel with media controls on information screens
- Added new Favourites section to the navigation side panel
- Remote bottom bar shortcuts now configurable through Settings
- Added watched indicator to movies and tv shows list
- Various UI tweaks, including new colors and icons
- Bug fixes

Version 2.2.0
-------------
- Redesign settings screen
- Redesign TV show details to include next episodes and seasons list
- Show volume level on the Now Playing screen
- Added various new sort options on movies, TV shows and albums lists
- Improved songs list, showing the artist name on each song
- Support sharing to Kodi plain video urls
- New option: keep screen on when using the remote
- Various UI tweaks
- Bug fixes

Version 2.1.0
-------------
- Add songs tab on Music section and Artist section and support for showing songs without album or artist
- Add addon browsing
- Show artist details when an artist is selected from the list
- New option: pause playing when in a phone call (requires permission to phone state on Android versions < 6.0)
- New option: keep the remote above the lockscreen
- Support for playing Vimeo URLs
- Improve library syncing
- Various UI tweaks
- Bug fixes

Version 2.0.0
-------------
- PVR support
- New animations on transitions from list to details screens
- Added option to play/queue entire album, artist or genre
- Improve library syncing
- Various tweaks
- Bug fixes

Version 1.5.0
-------------
- D-pad buttons can skip forward/backward when media is playing (if EventServer is enabled in the media center's configuration, and accessible in Kodi)
- Added new screen to show all cast in movies and tv shows
- Added vibration option to d-pad buttons
- Add stop button to remote screen
- Fix youtube share behaviour
- Czech translation
- Simplified Chinese translation
- Basque translation
- Spanish translation
- Bug fixes

Version 1.4.0
-------------
- Added support for sharing from youtube app to Kodi
- Visual tweaks
- Bug fixes

Version 1.3.0
-------------
- Remote redesign
- File browsing
- Fix Wake on Lan issues
- Bug fixes

Version 1.2.1
-------------
- Fix subtitle selection

Version 1.2.0
-------------
- Prepare for Official Remote status

Version 1.1
-----------
- Brazilian Portuguese translation (by Rafael Rosário @rafaelricado)


Version 1.1.0
-------------
- Replace Codec button with Context button on remote. Codec info is now available through a long click on Info button
- Added now playing notification
- Use hardware volume keys to control volume
- Italian translation (by Enrico Strocchi)
- Improved music library sync
- Visual tweaks

Version 1.0.1
-------------
- Fixed bug with In-app purchase key that was crashing Settings screen

Version 1.0.0
-------------
- New options to sort movies and tv shows
- Bulgarian translation (by NEOhidra)
- German translation (by jonas2515)

Version 0.9.2
-------------
- Added new actions in remote: update/clean library and toggle fullscreen
- French translation (thanks Kowalski!)
- Bug fixes and visual tweaks

Version 0.9.1
-------------
- Improved library sync;
- Automatically switch to remove after media start;
- Visual tweaks.

Version 0.9.0
-------------
- First version

