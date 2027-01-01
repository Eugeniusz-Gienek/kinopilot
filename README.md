[![Build App](https://github.com/Eugeniusz-Gienek/kinopilot/actions/workflows/build.yml/badge.svg)](https://github.com/Eugeniusz-Gienek/kinopilot/actions/workflows/build.yml)
# Kinopilot – remote for Kodi

Kinopilot is a remote for [Kodi](https://kodi.tv)® on Android. It's based on [Kore](https://github.com/xbmc/Kore), the official Kodi remote, keeps everything Kore does and adds a lot on top.

[<img src=".github/badges/apk.png" alt="Download the APK" height="48" align="middle">](https://github.com/Eugeniusz-Gienek/kinopilot/releases/latest)
[<img src=".github/badges/obtainium.png" alt="Get it on Obtainium" height="48" align="middle">](https://apps.obtainium.imranr.dev/redirect?r=obtainium%3A%2F%2Fadd%2Fhttps%3A%2F%2Fgithub.com%2FEugeniusz-Gienek%2Fkinopilot)
[<img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="72" align="middle">](https://eugeniusz-gienek.github.io/kinopilot/fdroid/repo?fingerprint=C999584EADFD131230D4F513F1496D2922AF21FD23FB5091BBE56EF3BE7CDBDF)

The first button opens the newest release, tap the file ending in `.apk` there. It's for Android 7 or newer. With Obtainium or F-Droid you also get the updates. [More about that](#download)

The thing that started it: in Kore (and in other remotes), one careless tap on a file in Files replaces the whole playlist. In Kinopilot you choose: add to queue, play next or play now.

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="160" alt="Files with previews and an A–Z strip">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="160" alt="Weather">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="160" alt="Side menu">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" width="160" alt="Music videos by tag">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="160" alt="Settings">
</p>

## What's different from Kore

**Files**
- Play / queue choice instead of a replaced playlist (asked only while something plays, always, or never)
- Previews for files without artwork: the video's own picture, a frame from the video or the cover inside a music file, with a per-file choice
- Sort, filter and an A–Z strip; folders among files or on top
- Folder listings cached, so big folders open instantly
- File details (codecs, resolution, HDR, audio tracks, subtitles), Kodi favourites, Kodi library update/clean per folder, library editing incl. artwork

**Now playing**
- Technical details of what's playing, live
- Swipe up on the bottom bar for the full Now playing screen, with volume and the playback menu
- Volume keys control Kodi by default, one volume popup at a time

**On the phone**
- Built-in player for Kodi's files and library: real 4K on phones that have such a screen, black bars cut off, zoom, sound delay for Bluetooth, a waveform instead of the plain slider, own decoders for DTS and other things phones don't play, picture in picture, music in the background. Playback moves between Kodi and the phone
- Kodi's sound on the phone instead of the TV, in sync with the picture
- Live view: Kodi's screen on the phone, used as a touchpad
- Music videos without the talking and the credits: set by hand with the wave of the sound to go by, or by [SponsorBlock](https://sponsor.ajay.app) if you switch that on (its data is under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/)). On the phone and on any Kodi, and the videos stay as they are. With the [YouTube Cast Receiver](https://github.com/Eugeniusz-Gienek/kodi-addons) add-on, Kodi can also do it by itself, with any remote
- Touchpad: the phone as a mouse for Kodi, with two buttons and the usual gestures, also without Live view

**More**
- YouTube casts saved to Kodi's music videos (with the YouTube Cast Receiver add-on from [my Kodi repository](https://github.com/Eugeniusz-Gienek/kodi-addons))
- Weather from Kodi's weather add-on (any of them), with provider and location picker
- Music videos section using Kodi's own library views
- Playlists for any video: what Kodi has in its library is stored there as tags, other files (your own clips, home videos) are remembered on the phone
- Wide view for lists of videos: big pictures, one per row upright, two or three lying down
- 4K and HDR videos have a mark, and it's a warning when the phone or tablet you'd play them on has no hardware decoder for them
- Videos that aren't in Kodi's library have a small mark. When Kodi leaves one out, Kinopilot says why and what gets it in: going by file names with [Music Videos by File Name](https://github.com/Eugeniusz-Gienek/kodi-addons#music-videos-by-file-name) (set up from the phone, on any Kodi), or an `.nfo` file it writes for you
- Sorted by artist, a song can be listed under everyone who's on it (off by default)
- Start screen setting
- Text input that fits what Kodi asks for (password, number, date…)
- Crash details on the next start, to copy into a bug report (nothing is sent anywhere)

## Download

The buttons are [at the top](#kinopilot--remote-for-kodi). APKs are attached to the [releases](https://github.com/Eugeniusz-Gienek/kinopilot/releases). If you want updates without checking that page, [Obtainium](https://github.com/ImranR98/Obtainium) can follow the releases for you.

There's also an F-Droid repository with the same APKs, for F-Droid and the other apps that read F-Droid repos. [Open it on your phone](https://eugeniusz-gienek.github.io/kinopilot/fdroid/repo?fingerprint=C999584EADFD131230D4F513F1496D2922AF21FD23FB5091BBE56EF3BE7CDBDF), or add it in the app under Settings → Repositories:

```
https://eugeniusz-gienek.github.io/kinopilot/fdroid/repo?fingerprint=C999584EADFD131230D4F513F1496D2922AF21FD23FB5091BBE56EF3BE7CDBDF
```

## Checking the APK

All Kinopilot release APKs are signed with the same key. To check one with [AppVerifier](https://github.com/soupslurpr/AppVerifier), copy this:

```
io.github.eugeniusz_gienek.kinopilot
F3:F0:45:42:59:C5:5B:57:EE:6A:0A:31:3E:79:C4:F0:0A:81:BE:73:89:B0:EF:2C:75:1D:A8:1C:CA:3B:2B:AF
```

Or on a computer: `apksigner verify --print-certs kinopilot-*.apk` should show the SHA-256 digest `f3f0454259c55b57ee6a0a313e79c4f00a81be7389b0ef2c751da81cca3b2baf`.

## Building

1. Install the Android SDK; the SDK and build tools versions are in `app/build.gradle`
2. `./gradlew assembleDebug`

That's without the player's own decoders, it uses the phone's then. `native/build.sh` builds them first (Linux, needs the Android NDK), and the app takes them along.

Tests: `./gradlew testDebugUnitTest`. Release builds are signed when the `KINOPILOT_*` signing variables are set (see `app/build.gradle`).

## Bugs and ideas

Please open an [issue](https://github.com/Eugeniusz-Gienek/kinopilot/issues). For a crash, the app shows the details on its next start – paste them into the issue.

## Privacy

Nothing is collected or sent anywhere, the app talks only to your Kodi. Details in [PRIVACY.md](PRIVACY.md).

## Credits and license

Kinopilot is a modified version of [Kore](https://github.com/xbmc/Kore) by the XBMC Foundation and the Kore contributors. Both are licensed under the [Apache License 2.0](LICENSE.txt); see [NOTICE](NOTICE). The player's software decoders contain parts of [FFmpeg](https://ffmpeg.org) under the [LGPL 2.1 or later](native/LICENSE-FFmpeg.txt).

Libraries used: [Media3](https://github.com/androidx/media), [Jackson](https://github.com/FasterXML/jackson), [Picasso](https://square.github.io/picasso/), [OkHttp](https://square.github.io/okhttp/), [EventBus](https://github.com/greenrobot/EventBus), [JmDNS](https://github.com/jmdns/jmdns), [ExpandableTextView](https://github.com/Blogcat/Android-ExpandableTextView).

Kodi® is a registered trademark of the XBMC Foundation. Kinopilot is not affiliated with or endorsed by the XBMC Foundation.
