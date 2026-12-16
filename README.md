# Jelly Remote (open source)

A Spotify Connect–style remote for [Jellyfin](https://jellyfin.org) and [Emby](https://emby.media):
pick a device that's playing (a TV, a browser, another phone) and control it from your Android phone.

This repository is the open-source edition of the app: everything in the free tier of
[Jelly Remote on Google Play](https://play.google.com/store/apps/details?id=com.dabjr.jellyremote),
licensed under the [GNU GPL v3.0 or later](LICENSE) (SPDX: `GPL-3.0-or-later`).

## What it does

- **Find your server**: UDP discovery plus an HTTP sweep of the phone's subnet (which catches servers in
  Docker, where broadcasts don't get through), or type an address.
- **Devices**: every session your account can control, with what each is playing.
- **Remote**: play/pause, seek, skip, previous/next, stop, volume and mute where the device supports them.
  The phone's volume buttons change the device's volume while the remote is open.
- **Library**: browse, search, Continue watching; Play, Resume, Play next, Add to queue on the selected device.
- **Move playback** to another device at the same position.
- **Audio and subtitle tracks**, picked from the phone.
- **Sleep timer**: pause after a time, or at the end of the episode or film.
- **Lock screen and notification controls** for the selected device.
- **Live TV channel list** with what's on now and next; Watch tunes the selected device.
- Translations: English, Spanish, French, German and Brazilian Portuguese.

## What's not here

The Google Play app also sells **Pro**, a one-time purchase that adds a TV remote for Google TV,
Fire TV and Samsung TVs (real TV volume, D-pad, opening the Jellyfin app), the Live TV guide grid,
a TV keyboard, Live TV recordings, and Watch on phone / Send to. Pro's code isn't in this repository.
The open-source app leaves those features out entirely: no locked buttons, no ads, no purchase flow,
and no analytics or tracking.

## Building

You need JDK 17 or newer and the Android SDK (compile SDK 37). Then:

```sh
./gradlew assembleJellyfinOssDebug   # Jelly Remote, for Jellyfin
./gradlew assembleEmbyOssDebug       # Remote for Emby
```

The APKs land in `app/build/outputs/apk/`. They install as `dev.jellyremote.oss.debug` and
`dev.jellyremote.emby.oss.debug`, beside the Google Play app rather than over it.

## Tests

```sh
./gradlew testJellyfinOssDebugUnitTest testEmbyOssDebugUnitTest
```

The unit tests and Robolectric UI tests run on the JVM. The end-to-end tests sign in to a real server and
are skipped unless you point them at one:

```sh
export JELLYFIN_TEST_ADDRESS=192.168.1.20:8096 JELLYFIN_TEST_USER=test JELLYFIN_TEST_PASSWORD=...
export EMBY_TEST_ADDRESS=192.168.1.20:8096 EMBY_TEST_USER=test EMBY_TEST_PASSWORD=...
```

Use a non-admin test account on a server you don't mind changing: the tests start fake TV clients
against it, play items on them, and change their playback state (and resume positions).

## How the code is laid out

Kotlin, Jetpack Compose, Hilt, MVVM. One app, two servers, two editions:

| Source set | What's in it |
| --- | --- |
| `app/src/main` | Everything shared: screens, view models, playback service |
| `app/src/jellyfin` | The Jellyfin API, through the [Jellyfin Kotlin SDK](https://github.com/jellyfin/jellyfin-sdk-kotlin) |
| `app/src/emby` | The Emby API, a small REST client over OkHttp |
| `app/src/oss` | The open-source edition's bindings |

Screens ask an `Edition` (`app/src/main/java/dev/jellyremote/edition/Edition.kt`) for extras. The
open-source edition adds none; the Google Play edition adds Pro there.

## Troubleshooting

### Jellyfin isn't open

The remote can only control a TV whose Jellyfin app tells the server it accepts remote control. If the app says Jellyfin isn't open on a TV where it is:

- Close the Jellyfin app on the TV completely and open it again. An app that was in the background while the server restarted may not report itself as controllable until it is reopened.
- On newer Jellyfin servers, some TV apps still sign in the older way. If the server has legacy authorization turned off (`EnableLegacyAuthorization` in `system.xml`), those apps can't be controlled. Turn it back on and restart the server, or update the TV app.
- Make sure you sign in to Jelly Remote with the same user as the TV, or an admin user. Other users' devices can't be controlled.

Still stuck? [Open an issue](https://github.com/Evildenny/jelly-remote-oss/issues).

## Contributing

Issues and pull requests are welcome. Please read [CONTRIBUTING.md](CONTRIBUTING.md) first: it explains the
short contributor agreement. Security problems go through [SECURITY.md](SECURITY.md).

## License and trademarks

Everything in this repository, code and artwork alike, is licensed under the GNU General Public
License v3.0 or later: see [LICENSE](LICENSE). That's a copyright license; it doesn't grant rights to
the names "Jelly Remote" and "Remote for Emby" or to their icons as trademarks: see
[TRADEMARKS.md](TRADEMARKS.md). Jellyfin and Emby are trademarks of their owners; this app isn't
made or endorsed by either project.

Copyright © 2026 DABJR LLC.
