<h1 align="center">
  <img src="docs/logo.png" width="420" alt="Skinny Launcher">
</h1>

<p align="center">Light. Skinnable. Skinny.</p>

<p align="center">
  <a href="https://github.com/hertn/skinny-launcher/releases/latest"><img src="https://img.shields.io/github/v/release/hertn/skinny-launcher?style=flat&amp;labelColor=15181e&amp;color=2ea44f&amp;label=version" alt="Latest version"></a>
  <a href="https://hertn.github.io/skinny-launcher/"><img src="https://img.shields.io/badge/Android%20TV-app-3ddc84?style=flat&amp;labelColor=15181e&amp;logo=android&amp;logoColor=white" alt="Android TV app"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue?style=flat&amp;labelColor=15181e" alt="MIT license"></a>
  <a href="https://ko-fi.com/hertn"><img src="https://img.shields.io/badge/support-%E2%9D%A4%20Ko--fi-ff5e5b?style=flat&amp;labelColor=15181e&amp;logo=kofi&amp;logoColor=white" alt="Support on Ko-fi"></a>
</p>

An Android TV launcher with real skins. Most TV launchers let you change the wallpaper, the colours and the icons. Here a skin changes all of it: layout, background, font, colours, sounds and animations. Three skins come with it, and you can make your own with a text file and some pictures.

> **100% vibe coded.** Every line of this app was written by AI (Claude) from plain-language instructions. I don't write code myself, so expect rough edges, and use it at your own risk.

**[Try it in your browser](https://hertn.github.io/skinny-launcher/try.html)** · **[Skin library](https://hertn.github.io/skinny-launcher-skins/)**

## Screenshots

<table>
  <tr>
    <td width="50%" align="center" valign="top"><img src="docs/vcr.jpg" width="100%" alt="The VCR skin: a numbered list of apps in an old video recorder font over a paused home video of a funfair ride, with the chosen app in a frame"><br><b>VCR</b></td>
    <td width="50%" align="center" valign="top"><img src="docs/village.jpg" width="100%" alt="The Snowy Village skin: a pixel-art village at night with fairy lights, a Christmas tree and Santa crossing the moon, with six apps in snowy window frames"><br><b>Snowy Village</b></td>
  </tr>
  <tr>
    <td width="50%" align="center" valign="top"><img src="docs/arcade.jpg" width="100%" alt="The Space Arcade skin: a ringed planet, a rocket, a UFO and little aliens in pixel art, with the words Player 1 Select above a row of apps"><br><b>Space Arcade, an example skin</b></td>
    <td width="50%" align="center" valign="top"><img src="docs/standard.jpg" width="100%" alt="The Standard skin: a row of film posters over a blue glow, and a glass panel with six apps along the bottom, Stremio chosen"><br><b>Standard</b></td>
  </tr>
  <tr>
    <td width="50%" align="center" valign="top"><img src="docs/os27.jpg" width="100%" alt="The OS 27 skin: a series fills the screen with its title in its own lettering, over a glass dock with six apps, Stremio chosen"><br><b>OS 27, from the skin library</b></td>
    <td width="50%" align="center" valign="top"><img src="docs/cc-os27.jpg" width="100%" alt="The control center in the OS 27 skin: glass buttons at the top right over a darkened picture"><br><b>Its control center</b></td>
  </tr>
  <tr>
    <td width="50%" align="center" valign="top"><img src="docs/flip.jpg" width="100%" alt="Settings in the Standard skin: Snowy Village is being looked at, with a preview of it on the left, dots under it, and the line Press OK to use"><br><b>Flipping through skins</b></td>
    <td width="50%" align="center" valign="top"><img src="docs/grid.jpg" width="100%" alt="All apps in the Standard skin: a glass panel with the first six apps on top and more below, with YouTube chosen"><br><b>All apps</b></td>
  </tr>
</table>

Standard, Snowy Village and VCR come with the app. [OS 27](https://github.com/hertn/os-27), [Space Arcade](https://github.com/hertn/space-arcade), [Teletext](https://github.com/hertn/teletext) and more are in the [skin library](https://hertn.github.io/skinny-launcher-skins/).

## Features

- Flip through skins in Settings, with a preview that shows your own apps
- Send skins and videos from a phone (scan the code on the TV) or a computer (drag and drop). A skin with a mistake is refused, with the reason and the line
- Your own videos behind the menu, in skins that use one, like VCR. The TV turns the first two minutes into a small copy and deletes the original
- The Standard skin shows films and series offered by your apps, such as Jellyfin or Stremio. The TV asks once for permission
- Stremio can also show what is popular and new: hold OK on it, then Top shelf
- Control center: hold Home in any app for a sleep timer, inputs, sound output and more. It looks and moves like your skin
- Hold OK on an app to open, move, hide or uninstall it, or to pick what it shows on the top shelf
- The Standard skin draws nothing while you do nothing
- If a skin ever stops the launcher, it starts again with the Standard skin
- Skins from the skin library can be updated on the TV: Settings shows "Update available"
- Checks GitHub for a new version only when you open its About page, and the skin library for newer skins only when you open Settings with skins from there. Stremio's public list of titles is fetched only if you pick a popular or new row. No ads, no account and no tracking

## Install

You need Android 8.0 or later.

1. Download the latest APK from the [Releases](../../releases) page.
2. Turn on Developer options on the TV: Settings > Device Preferences > About, tap "Build" 7 times, then enable USB/network debugging.
3. Install it with `adb`:
   ```
   adb connect <tv-ip>:<port>
   adb install -r Skinny-Launcher-x.y.apk
   ```
4. Open Skinny Launcher, go to its Settings and choose **Use as home screen**. If it is not among your apps, open it from the TV's Settings > Apps > Skinny Launcher > Open.

Some TVs do not let you change the home screen. Skinny Launcher still works there as a normal app.

**Going back:** choose another home app in the TV's settings, or uninstall Skinny Launcher. Uninstalling also deletes the skins and videos you added.

## Remote control

| Button | What it does |
| --- | --- |
| Arrows | Move. Hold to go faster |
| OK | Open the app |
| Hold OK / Menu | Open, Move, Top shelf, Hide, App info, Uninstall |
| Back | One step back in menus |
| Hold Home | Open the control center, once it is turned on |
| 0-9 | Open an app by its number, in skins with numbers |

Where Settings is depends on the skin: above or below the apps, or to the right of a list.

## Control center

Hold Home in any app to get to Wi-Fi, Bluetooth, sound, inputs, a sleep timer and more. It looks like the skin you use.

<table>
  <tr>
    <td width="50%" align="center" valign="top"><img src="docs/cc-village.jpg" width="100%" alt="The control center in the Snowy Village skin: a wooden sign with snow on it and fairy lights, with pixel-art buttons for Wi-Fi, Bluetooth, sleep timer, sound, inputs, accessibility and turn off"><br><b>Snowy Village</b></td>
    <td width="50%" align="center" valign="top"><img src="docs/cc-standard.jpg" width="100%" alt="The control center in the Standard skin: a blue glass panel at the top right with round icons for Wi-Fi, Bluetooth, sleep timer, sound output, inputs, accessibility and turn off, over film posters"><br><b>Standard</b></td>
  </tr>
  <tr>
    <td width="50%" align="center" valign="top"><img src="docs/cc-vcr.jpg" width="100%" alt="The control center in the VCR skin: a blue menu of an old video recorder with a yellow bar on Wi-Fi"><br><b>VCR</b></td>
    <td width="50%" align="center" valign="top"><img src="docs/cc-arcade.jpg" width="100%" alt="The control center in the Space Arcade skin: a panel with the word Paused and a list in pixel letters, ending with Game over"><br><b>Space Arcade</b></td>
  </tr>
</table>

It is off until you turn it on: in Skinny Launcher's Settings choose **Control center**, then **Turn on**, and pick **Skinny Launcher control center** in the list. Android only lets an accessibility service notice the Home button, so it is one. It sees which buttons are pressed on the remote. With a skin that has glass buttons it also takes one picture of the screen when it opens, to blur it behind them. It keeps and sends nothing. The first time you open Bluetooth or Sound output, Android asks if Skinny Launcher may use nearby devices: that is for the list of your headphones.

Android does not let apps switch Wi-Fi on and off, so that button opens the TV's network page.

If Android 13 or newer says the setting is restricted, install the app with `adb` as above, or turn it on from a computer (this replaces other accessibility services that are on):

```
adb shell settings put secure enabled_accessibility_services app.skinnylauncher/app.skinnylauncher.ControlService
```

## Make a skin

A skin is a folder with a `skin.json` and its pictures, fonts, sounds and videos. There is no code in it. **[SKINS.md](SKINS.md)** explains everything a skin can set. You can also give that file to an AI and say what you want.

To share it, put it in a public GitHub repository of your own and add it to the [skin library](https://hertn.github.io/skinny-launcher-skins/). A robot checks it and lists it. To update it, raise its `version` on GitHub.

Limits, because TVs have little space: 25 MB for a skin, 300 MB for a video before it is converted, and 5 videos of your own.

## Known limits

- No screen reader (TalkBack) support yet
- The page for adding skins works only while **Add skins and videos** is open on the TV, and only on your home network. Anyone on that network can use it during that time

## Build from source

Open the project in Android Studio, or run `./gradlew assembleRelease`. The code is Kotlin with no libraries: `Stage.kt` draws every screen, `Skin.kt` reads skins, `Tape.kt` plays the video behind the menu and `PhoneLink.kt` serves the page for adding things.

## Support

Skinny Launcher is free, with no ads or subscriptions. If you enjoy it, you can [buy me a coffee on Ko-fi](https://ko-fi.com/hertn).

## License

MIT. See [LICENSE](LICENSE). The videos, fonts and sounds from others are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
