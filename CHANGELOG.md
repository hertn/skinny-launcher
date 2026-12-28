# Changelog

## 1.4.2

- Skinny Launcher also shows up in the apps list of Android boxes with a phone-style home screen

## 1.4.1

- OS 27 and other skins with clear glass move much more smoothly on slower TVs: about 60 pictures a second instead of 40 on a Philips from 2019
- Right on the last app of a row stays there, and so does Left on the first one. Down goes to the next row
- OK and Back make their sound when the button goes down, not when it is let go
- Sounds keep their pitch when you press fast. Only the clicks of a tape still vary a little

## 1.4

- The Back button can have a sound of its own. OS 27 has one, from its version 1.2
- The page for adding skins says so when a skin or video cannot be removed
- For skin makers: `sounds` can have `close`, for the Back button

## 1.3

- New skin in the skin library: OS 27, with full-screen pictures and a dock of clear glass. It needs this version
- Apps that offer wide pictures next to their posters, such as Stremio, can fill the screen with them, with the title in its own lettering. OS 27 does
- Stremio: hold OK on it > Top shelf also offers Popular films, Popular series, New films and New series

For skin makers, all explained in SKINS.md:

- `shelf`: `logo` for wide pictures with the title on them, `seconds` for how long each picture stays, `hint` for "Press up for full screen", for good or for some seconds, and `dots`
- Clear, thick glass that squeezes the picture at its edges and shines in its colours, for the dock and anywhere else: `"glass": "clear"`, `bend`, `push`, `shine`
- Settings button: any picture in its own colours, several to pick from, and it can open the control center: `ownColors`, `choices`, `opens`
- Control center: every button anywhere and in any size, with frosted glass, also over other apps (Android 11 and later): `pieces`, `style`, `glass`. Extra buttons for search, controller, Settings and profile picture: `extra`

## 1.2

- Control center: hold Home in any app for Wi-Fi, Bluetooth, sleep timer, inputs and more, and to switch the sound between the TV and your Bluetooth headphones. Turn it on in Settings
- It looks and moves like the skin: glass in Standard, a snowy sign in Snowy Village, a blue menu in VCR
- Skins can design their own and pick how it opens and closes: `controlCenter`

## 1.1

- Snowy Village has 8-bit sounds
- Pick what the top shelf shows for an app: hold OK on the app, then Top shelf
- VCR opens apps with TV static instead of the zoom
- Skins can use it too: `"open": "static"`

## 1.0.1

- Skins can have a row of buttons: inputs, app store, skins, light or dark, and settings
- Skins can have a light and a dark version
- Skins can have an icon to pick from a set
- Skins from the skin library can be updated on the TV: Settings shows "Update available"
- VCR starts with the funfair video. Fireworks is still there, under Tape in Settings
- Wide app logos are no longer cut off on square tiles

## 1.0

First version.

- Three skins: Standard, VCR and Snowy Village
- Your own skins and videos, sent from a phone or computer
- What your apps have to show, above them on the home screen (Standard skin)
- Try the skins in your web browser first
- A skin library to get more skins from, and to share your own
- Move and hide apps by holding OK
