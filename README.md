# MediaKaki

A floating media widget for the Screenmate One. In split screen it sits over the Tesla media player
and shows what Android is playing.

<p align="center">
  <img src="docs/screenshot.png" width="420" alt="MediaKaki over the Tesla media player, showing a song from Spotify">
</p>

- Supports media apps such as Spotify, YouTube Music and Apple Music. Choose which ones it shows.
- Fits over the current Tesla media player. Drag it to move it, or drag its bottom right corner to
  resize it; the target button puts it back.
- Sits on the right of the screen, or on the left if you choose that in the app.
- **Stop MediaKaki** in the app turns it off completely until you next open it.
- Its notification has buttons to hide or show the widget, open the settings, or close MediaKaki
  (the same as Stop).
- Spinning cover, title, artist, source app, progress and playback controls. The card takes its
  colours from the cover.
- A light in the cover's colours travels round the disc while music plays.
- Animations stop while the screen is off, and can be switched off to save CPU; long titles still
  scroll.
- Optional timed lyrics: tap the lyrics button on the widget to see the current line and the next
  one. They come from [LRCLIB](https://lrclib.net), KuGou and NetEase. Finding and syncing them is
  best effort: some songs have none, and some lines may run early or late.
  With live audio, such as radio stations, your mileage may vary.
  Lyrics are off until you turn them on; while on, the song's title and artist are sent to those
  services.

It needs Android 8 or newer and only sees media playing on the Android device, not the car's own
radio or streaming.

## Install

1. On the Screenmate, open the [latest release](https://github.com/alwaysmod/MediaKaki/releases/latest)
   and download `MediaKaki.apk`.
2. Open the downloaded file. If Android asks, allow your browser to install unknown apps.
3. Open MediaKaki and tap to grant a permission it asks for. On the Screenmate One, Android blocks
   it the first time as a "restricted setting". This is expected for apps from outside the Play
   Store.
4. Allow restricted settings:
   1. Open MediaKaki's **App info** page (press and hold the app icon, then tap **App info**, or
      find it under **Settings → Apps**).
   2. Tap **⋮** (three dots) at the top right.
   3. Tap **Allow restricted settings** and confirm.
5. Go back to MediaKaki and grant the permissions it asks for.

## Updates

MediaKaki asks GitHub once a day whether there is a newer release, and tells you with a silent
notification, once for each version. You can also use **Check for updates** at the bottom of the app.
Nothing is downloaded until you tap **Update**, and
Android asks you to confirm the install. The first time, you also have to allow MediaKaki to install
apps. MediaKaki opens again once it has updated. Apart from lyrics, when you turn them on, this is
the only thing it uses the internet for.

## Permissions

The app asks for notification access (to see what is playing), "display over other apps" and, on
Android 13 or newer, notifications. It asks to install apps only when you first update.

If Android blocks one as a "restricted setting", follow step 4 under [Install](#install). If your
device has no such option, use adb:

    adb shell cmd notification allow_listener com.mediakaki/com.mediakaki.MediaListener
    adb shell appops set com.mediakaki SYSTEM_ALERT_WINDOW allow

## Build

You need Linux on x86-64, JDK 17 or newer, Python 3 and curl.

    ./fetch-toolchain.sh   # once: downloads the build tools
    ./build.sh             # runs the tests, produces build/MediaKaki.apk

The fonts in `assets/fonts` are cut down to Latin letters with `trim-fonts.py`, which needs
fonttools; Android's own fonts cover everything else.

The Android SDK tools are under
[Google's SDK licence](https://developer.android.com/studio/terms). `release.keystore` is created on
the first build. Keep it, or devices will refuse your updates.

## Licence

[MIT](LICENSE). The bundled fonts, Space Grotesk and Inter, are under the
[SIL Open Font License](assets/fonts/).

Not affiliated with or endorsed by Tesla, Screenmate or any of the media apps.
