# Privacy policy

Kinopilot is a remote for Kodi. It doesn't collect any data about you and nothing in it sends anything to me or to anybody else. No accounts, no ads, no analytics, no crash reporting services.

## What the app talks to

- **Your Kodi.** The app connects only to the media centers you add yourself. Library, artwork, playlists, weather and so on all come from there.
- **Your local network**, to find Kodi automatically (zeroconf).
- **Files from your phone.** The app sees only the folders you add in Local Files and the files you pick or share with it, through Android's own pickers. When you play or queue one of them on Kodi, the app runs a small web server on the phone so Kodi can fetch the file over your network. Each link has a random token in it, so only Kodi, which gets the link, can download it.
- **Your browser.** A few screens can search the web for a title or a name. That opens your browser, and from there it's between you and the website.

## What stays on the phone

- Settings, the media centers you added (with their usernames and passwords, if your Kodi needs them), the cached library, pictures you set for folders and the list of folders added to Local Files are kept in the app's own storage.
- How loud a video or a song is where, for the waveform in the player. That's about 1 kB for each one you played, in Android's cache folder, under a number that doesn't tell which one it was.
- If the app crashes, the error is saved on the phone and shown to you the next time you open it. It goes somewhere only if you share it yourself.
- Settings export writes a file to a place you pick. Usernames, passwords and the Local Files folders are never in that file.

## Permissions

- Internet, network and Wi-Fi state, multicast: talking to Kodi on your network and finding it.
- Phone state: only for the optional "pause during phone calls" setting, and it's asked for only when you switch that on.
- Storage, on Android 10 and older only: saving files you download from Kodi.
- Foreground service and notifications: the now playing notification with media controls.
- Vibrate: a short vibration when you press a button. It can be turned off in the settings.

## Changes

This file lives in the app's repository, so any change to it is visible in the history.

## Contact

Questions go to the issue tracker: https://github.com/Eugeniusz-Gienek/kinopilot/issues

Eugeniusz-Gienek, December 2026
