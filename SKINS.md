# Making a skin

A skin is a folder. It holds one file called `skin.json` and the pictures, fonts, sounds and videos it uses. There is no code in a skin.

**With AI:** give it this file and `app/src/main/assets/skins/standard/skin.json`, and say what you want ("make me a skin that looks like a Game Boy").

**By hand:** copy the `standard` or `vcr` folder from `app/src/main/assets/skins/` and change it.

## Put it on the TV

On the TV open Settings in the launcher, then **Add skins and videos**. On a computer on the same home network, open the address it shows (the TV's own address and `:8080`) and drag the skin folder (or a .zip of it) onto the page. A phone can scan the code instead and send a .zip. If something is wrong, the page tells you what and on which line, for example `Line 5: "date.color" must be a colour like #ffe94a`. The same name again replaces the old skin, and if that skin is on, the TV shows the change at once: keep the page open while you work on it.

Then choose it in Settings under **Skin**.

Or over adb:

    adb push myskin /data/local/tmp/
    adb shell cp -r /data/local/tmp/myskin /sdcard/Android/data/app.skinnylauncher/files/skins/

## Rules

- Positions and sizes are in pixels. The screen is 1920 x 1080, or 1440 x 1080 for a `4:3` skin (black at the sides). `x` and `y` are the top left corner.
- Keep text and tiles 50 pixels or more from the edges: some TVs cut them off.
- Colours are `#RRGGBB`, or `#RRGGBBAA` where the last two digits are how solid it is (`00` invisible, `ff` solid).
- Files must be in the skin folder itself. Names may use letters, digits, spaces, `.`, `-` and `_`.
- A word the launcher does not know is an error, so typos are found.

## Everything a skin can set

**Bold** = must be there.

| Where | What |
|---|---|
| top level | **name**, `screen` (`"16:9"` or `"4:3"`), `font` (`"sans"` or a .ttf/.otf file), `uppercase` (true/false), `settingsName`, `version` (your own number for the skin, such as `"1.0"`; a higher one is an update, see the end of this page; needs Skinny Launcher 1.0.1) |
| **background** | `color`, `image`, `shade` (0-1, darkens the lower half), `videos` (list of tapes, see below), `onMove` (`"wind"`), `shadeLeft` (0-1, darkens the left of a tape), `scene` (a moving picture, see below) |
| `clock`, `date` | **x**, **y**, **size**, **color**, `weight` (100-900, only for `"sans"`), `align` (`"left"`, or `"right"`: then x is the right edge), `shadow` (a colour), `blink` (true: the clock's colon blinks) |
| `status` | the same as `clock`, plus the words shown: `idle`, `forward`, `back` |
| **apps** | **layout** (`"row"`, `"grid"` or `"list"`), **x**, **y**, **width** (of one tile or line), `corner`, `color`, **selected** |
| apps, row and grid | `gap`, `rowGap`, `columns`, `name` { `show` (`"selected"` or `"never"`), `size`, `color` }. `shape`: see Tile shape |
| apps, list | **rowHeight**, **size**, `numbers` (true: 1-9 and 0 in front, and the number keys open apps) |
| **selected** | `color`, `background`, `border`, `borderWidth`, `grow` (1-2, tiles only) |
| `picture` | a large picture of the chosen app: **x**, **y**, **width**, `corner`, `border`, `borderWidth` |
| `settingsButton` | a Settings button of its own instead of a place among the apps. Reached with Up or Down from a row or grid, depending on where it stands (always Up with a `dock`), and with Right from a list. **x**, **y**, **size**, **color**, `background`, **selected**, `corner` (round without it), `image` (your own icon, painted in `color`), `ownColors` (true: the picture as it is, such as a photo, cut to the shape of the button), `choices` (up to 12 pictures the owner of the TV picks from in Settings, under Icon; `image` is one of them), `opens` (`"control"`: going there opens the control center; give that a `launcher` button then, or nobody finds the Settings), `textSize` (writes the name next to the icon), `buttons` (a row of buttons, see below), `gap`, `names` (**size**, `color`: the name under the chosen button) |
| `icons`, `decorations`, `animations` | your own app pictures, pictures and words anywhere, and how things move: see below |
| **menu** | how Settings looks: **x**, **y**, **width**, **rowHeight**, **size**, **color**, `corner`, `background` (covers the screen), **title** (like `clock`), **selected** |
| credits | who made what, shown in Settings under **Skin credits**: `{ "Creator": "your name", "Font": "its maker" }`. Any words you like, up to about 20 letters each side. Name everyone whose picture, font, sound or video you use |
| **options** | the box that opens when OK is held: **x**, **y**, **width**, `corner`, `background`, `border`, `borderWidth`. Its lines look like `menu` |
| `effects` | `scanlines` (0-10), `static` (0-16, tapes only), `fringe` (0-10, colour edges on text), `roundScreen` (0-200), `squiggle` (true: the large picture is pulled apart on each move) |
| `sounds` | `forward`, `back`, `open`: short .wav or .ogg files. Keep `forward` and `back` under 0.1 s, soft and without echo: they play on every press, and the launcher turns them down when someone flips fast. `open` plays when an app starts and can be about a second. `close` is the same for the Back button (needs Skinny Launcher 1.4) |

Settings is always there: at the end of the apps, or as `settingsButton`. A skin cannot hide it.

**A row of buttons** (needs Skinny Launcher 1.0.1): `settingsButton.buttons` is a list, the first one stands at `x`, `gap` is the room between them. Each has **does**, `image` (a white icon on a see-through background, painted in `color`) `color` and `ownColors`. `does` is one of `inputs` (HDMI and the like), `store` (the app store), `skins`, `light` (switches between light and dark) and `settings`, which must be in the list. A button the TV has no use for is left out, and the rest stay in the middle.

**Light and dark** (needs Skinny Launcher 1.0.1): `dark` holds only what changes in the dark, written like the rest of the skin: `"dark": { "background": { "color": "#2d2d2d" }, "clock": { "color": "#ffffff" } }`. A list, such as `decorations` or `buttons`, is replaced as a whole. The choice is also in Settings, under Colours.

`examples/Space Arcade` uses all of the next four parts.

## Fonts

`font` at the top level is for the whole skin. These can have a `font` of their own (a .ttf/.otf file, or `"sans"`): `clock`, `date`, `status`, `page`, `apps`, `name` in `apps`, `menu` and its `title`, `settingsButton`, `title` and `about` in `shelf`, `posters`, and every decoration.

## Your own app pictures

    "icons": { "com.netflix.ninja": "films.png", "com.google.android.youtube.tv": "youtube.png", "settings": "cog.png" }

Left is the name Android knows the app by. The page that puts skins on the TV lists the names of all apps on that TV, at the bottom. Some common ones: `com.netflix.ninja`, `com.google.android.youtube.tv`, `com.disney.disneyplus`, `com.amazon.amazonvideo.livingroom`, `com.spotify.tv.android`, `com.plexapp.android`, `org.xbmc.kodi`, `org.jellyfin.androidtv`, `com.stremio.one`. `settings` is the Settings tile, for skins without a `settingsButton`.

Draw them 16:9, 640 x 360 is plenty (or in the `shape` of your tiles). See-through parts stay see-through. Apps you leave out keep their own picture, and names of apps that are not on the TV do no harm.

## Pictures and words anywhere

`decorations` is a list. Each one has **x**, **y** and either an `image`, a `text` or `glass`.

- `image`: `width`, `height` (one is enough, the other follows), `sharp` (true: no smoothing, for pixel art), `frames` (how many pictures stand under each other in the file), `fps`.
- `text`: `size`, `color`, `weight`, `font`, `room` (the most width it may take). `{app}` becomes the name of the chosen app, `{time}` and `{date}` the time and the date.
- `glass` (true, needs Skinny Launcher 1.3): a piece of clear glass with **width**, **height**, `corner`, `background`, `bend`, `push` and `shine`, as in the `dock`. With `hug` its left edge stays that far from the clock, however long the time is.
- `choices`: up to 12 pictures the owner of the TV can pick from in Settings, under Icon, such as `["cat.png", "fox.png"]`. `image` is the one shown first and must be in the list. When it stands above a row or grid with a `settingsButton` below, Up reaches it and OK opens the pictures. Square pictures of about 320 x 320 look best; the file name is the name people see. Only one decoration can have them (needs Skinny Launcher 1.0.1).
- pictures and words: `align` (`"left"`, `"center"`, `"right"`: what `x` means), `solid` (0-1), `front` (true: over the apps instead of behind them), `on` (`"home"`, `"settings"` or `"both"`), `blink` (seconds from one blink to the next), `wave` and `waveSeconds` (floats up and down this far, this slowly).

## Animations

`animations` picks from ready-made ones. Every speed goes from 0.25 to 4, and 1 is normal.

| What | Choices |
|---|---|
| `move`, `moveSpeed`: going to another app | `"instant"`, `"smooth"`, `"bouncy"`, `"steps"` (in jumps, like an old game). In a list, the bar slides |
| `selected`, `selectedSpeed`: the chosen app | `"none"`, `"pulse"`, `"glow"` (in the colour of its border), `"float"`, `"shake"` (once, when it is chosen) |
| `open`, `openSpeed`: an app opens | `"none"`, `"fade"`, `"zoom"`, `"off"` (like an old TV going off), `"static"` (like changing the channel, needs Skinny Launcher 1.1) |
| `background`, `backgroundSpeed`: other artwork in the `shelf` | `"cut"`, `"fade"`, `"slide"`, `"static"` |

`pulse`, `glow`, `float` and moving decorations keep the TV drawing all the time. Use few big ones. With `"move": "steps"` everything moves 15 times a second instead of 30, which suits pixel art and is half the work for the TV.

## Teletext logos

`pages` in `apps` (list layout) gives every app a page number, starting with this one, in `numberColor`. Typing three digits on the remote opens that app, and 100 opens Settings. `page` (like `clock`) shows the number of the chosen app and the digits being typed.

`"teletext": true` in `picture` draws the logo of the chosen app in teletext blocks of 18 x 14.4, made on the TV from the app's own picture. `height` sets how much room it has, `settings` is a picture for while Settings is chosen (one dot of it is one block).

## Glass and dock

- `"glass": true` in `effects`: the menu, the box of options and the dock show the wallpaper blurred behind them. Give them a see-through `background`.
- `dock` in `apps`, for a grid at the bottom of the screen: a panel behind the first row (**x**, **y**, **width**, **height**, `corner`, `background`). Going down from it opens the whole grid, with its top at `open`. `restOverlay` and `restSelectedOverlay` give the rows under the first one an overlay of their own (see Pixel tiles). `"glass": "clear"` is a thick piece of clear glass: what lies up to `push` outside it is squeezed into its edges, `bend` deep (54), and its rim takes the colours of the picture. `shine` is the colour of a thin line of light on top of that.
- `shadow` (0-1) in `selected` of `apps`: a soft shadow under the chosen tile. `rowBackground` in `menu`: a colour behind every line.

## Tile shape

`shape` in `apps`: how many times as wide as high a tile is, 1.78 (16:9, like TV banners) without it. Other shapes cut a little off the banner. `borderGap` in `selected`: room between the tile and its border.

## Shelf

`shelf`, for a row or a docked grid, shows what the chosen app has to offer: films, series or videos with a big picture and a few words, one after the other. The name is written only when the picture is not wide, because wide ones have it in them. Up from the apps goes into it: Left and Right look through, OK opens, Down or Back goes back. The apps supply this themselves; the TV asks once for permission to read it. An app that supplies nothing gets a glow in the colours of its logo. **title**, `about` (like `clock`; leave it out for no descriptions), `width` (room for the words). With `posters` the shows stand side by side, and only artwork at least 1200 wide fills the screen: **x**, **bottom**, **height**, `gap`, `corner`, `headingSize`, `color`, `selected` (like in `apps`; without it the chosen poster looks like the chosen app). `seconds` is how long each picture stays (9). `logo` { **x**, **bottom**, `width`, `height` } lets apps that supply a wide picture without words next to each poster, such as Stremio, fill the screen with it too: the title stands there in its own lettering, not bigger than that. `hint` { **y**, `x`, `text`, `size`, `color`, `weight`, `font`, `seconds` } writes "Press up for full screen" under a small arrow while there is a picture to see alone; with `seconds` it fades away that long after coming home. `dots`: how far down the dots of several shows stand; with it they show only while the picture is alone. `shade` (0 to 1) is how dark the bottom and the left of the pictures get (1).

`names` in `dock`: true shows the name of the chosen app in the first row too. `"smooth": true` in `effects`: springy tiles, a gliding bar in Settings, tiles that wiggle while they are moved.

## Control center

Holding Home opens the control center over any app: clock, Wi-Fi, Bluetooth, sleep timer, sound, inputs, accessibility, settings, turn off, and a notice when a skin has an update. Every skin has one: without `controlCenter` it is a plain panel in the colours of `menu`. A button the TV has no use for is left out, and the devices to choose from come in the same buttons, so leave room for eight and expect fewer. (Needs Skinny Launcher 1.2. Older versions ignore it, so a skin that has one still works there.)

`controlCenter` is the panel:

- **x**, **y**, **width**, `corner`, `background`, `backgroundEnd` (fades into this one), `border`, `borderWidth`. Without `height` it is as high as what is in it, with `pad` under the last thing.
- `dim` (0-1): how much darker the rest of the screen gets.
- `open`: the animation, for opening and closing. Pick one:
  - `"slide"` (without `open`): in from the right, and back out
  - `"drop"`: falls from the top and bounces, then is pulled up again
  - `"fade"`: appears and disappears softly
  - `"static"`: TV noise like changing the channel, then an old TV going off
- `picture`: a PNG as the panel, with `image`, `x` and `y` as in `overlay`. Make it for the highest panel: a lower one leaves out some of its middle and keeps the lowest `foot`. With `pixels`, each dot of every picture here becomes a block this big.
- `clock`, `date` and `title` as elsewhere. The words of the title are its `idle`, or "Control center".
- **buttons**: **x**, **y**, **width**, **height** of the first one, `columns` (2; with 1 it is a list with the values at the right), `gap`, `rowGap`, `corner`, **size**, `valueSize`, `weight`, **color**, `valueColor`, `shadow`, `background`, `font`, `overlay`, `selectedOverlay`, **selected**. Pictures: `iconSize` (0 for none), `iconColor`, `iconBackground` (a round spot behind it), `iconOn` (that spot while the thing is on), `iconX`, `iconY`. Words: `textX`, `textY`.
- `note` is the notice under the buttons, `settings` a round or square button with the gear, with its own `x`, `y`, `width` and `height`. Both take everything else from `buttons`. Without `settings` it is one of the buttons.
- `names` and `icons` give buttons other words and pictures: `wifi`, `bluetooth`, `sleep`, `sound`, `inputs`, `accessibility`, `settings`, `off`, and `note` (picture only). `\n` in a name starts a new line. The pictures are drawn in one colour, unless `ownColors` is true.

These need Skinny Launcher 1.3:

- `pieces` puts every button at a place and in a size of its own, without a panel if you leave its `background` out: `"pieces": { "off": { "x": 1424, "y": 131, "height": 205, "style": "stacked" }, "wifi": { "x": 1648, "y": 131 }, ... }`. Each needs **x** and **y** and takes the rest from `buttons`. All eight must be there (`settings` not, when it has a block of its own). In a row of equal buttons the rest move up when one is missing, such as `inputs` on a TV without any. The arrows go to the nearest one. The devices and inputs to pick from still use the rows of `buttons`.
- `style`, in `buttons` or one piece: `"side"` (the picture left of the words), `"stacked"` (above them, in the middle) or `"icon"` (only the picture).
- `iconLit`: the colour of the picture while the thing is on. `shine`: a thin line of light round the button.
- `glass` (true): what is behind the button is smeared, like frosted glass, in deeper colours. Towards its edge the glass gets clearer and bends the picture, and the rim glows in its colours. Over a bright picture the button darkens itself, so white words stay readable. Over other apps this needs Android 11; on older TVs the `background` is made thicker there by itself. `bend` (20) and `push` squeeze the edges, as in the `dock`. `blur` (true), next to `buttons`, smears the whole screen behind them; keep `bend` at 0 then, or the glass seems shifted. While a film plays it stays sharp and moving, unless the TV can blur it by itself (some with Android 12).
- `extra`: more buttons, `["search", "controller", "launcher", "profile"]`. A place in `pieces` is enough to get them. `launcher` opens the Settings of Skinny Launcher. `profile` shows the picture picked from the `choices`, round, and opens them. Search is only there on a TV that has a search app.
- `start`: the button that is chosen when it opens (`"wifi"`).
- `hideOff` (true): a button leaves out the word Off, and a name of two lines keeps both.
- `hidesClock` (true): the clock, the Settings button and the decorations of the home screen are gone while it is open.

The smallest one that works:

```json
"controlCenter": {
  "x": 1152, "y": 48, "width": 720, "background": "#171c36", "open": "drop",
  "clock": { "x": 1190, "y": 80, "size": 76, "color": "#ffffff" },
  "buttons": { "x": 1188, "y": 220, "width": 314, "height": 128, "size": 27, "color": "#ffffff",
               "selected": { "color": "#10131a", "background": "#ffffff" } }
}
```

To copy from: Standard (tiles), VCR (list) and Snowy Village (pictures) in the app, [OS 27](https://github.com/hertn/os-27) (every button in its own place, clear glass), Space Arcade and Teletext in [examples](examples). With `dark`, it can have other colours in the dark: `"dark": { "controlCenter": { "background": "#17191b" } }`.

## Preview

Settings shows a small picture of the skin that is being looked at. The TV draws it itself. `preview` in `menu` says where in your skin: **x**, **y**, **width**, `corner`, `border`, `borderWidth`; without it, it is at the bottom right. A skin with `videos` can give an `image` too, and the preview shows that instead of the tape.

## Pixel tiles

In `apps`, for the row and grid layouts:

- `pixels`: draws app pictures in blocks this big, in few colours, like an old game. Use sizes and gaps that divide by it.
- `overlay`, `selectedOverlay`: a PNG laid over every tile, such as a window frame. `image`, and `x` and `y` for how far left of and above the tile it starts. With `pixels` each dot of the PNG becomes one block.
- `spread` (row only): the chosen tile grows upwards and the others make room for it.

## Scenes

A `scene` in `background` is a small moving picture, blown up to fill the screen. `village` is a full example.

- `width`, `height`: its real size, 480 x 270 without them. Small is the point: it keeps a slow TV fast.
- `step`: how far the camera moves for each app, until the layers run out (in a grid: for each column). Choose it so the end comes at about the sixth app: many people never go further. `snow`: 0-10.
- `things`: the pictures in it, from back to front. Each one has:
  - **image**: a PNG. `frames`: how many pictures stand under each other in it. `fps`: how fast they change.
  - `at`: where it stands, such as `[[10, 20]]`. More places make more copies.
  - `depth`: 0 stands still, 0.2 is far away, 1 is close. Make layers with depth wider than the scene.
  - `speed`: dots a second to the right. `every`: starts over after this many seconds. `start`: how far into that it begins. `shown`: seen only this many seconds each time.
  - `wave`, `waveSeconds`: sways up and down this far, this slowly.

Save the PNGs with 256 colours or fewer (indexed).

## Tapes

A tape is the video behind the menu. It winds forward and back as you move, and starts over at the end. A longer tape repeats less: 30 to 60 seconds is best. Put any video in the skin: when the skin arrives through that page, the TV turns the first two minutes into a tape by itself. People can also send their own videos the same way; those can be chosen in every skin that has `videos`.

TVs have little room, so there are limits: 25 MB for a skin, 300 MB for a video before the TV converts it, and 5 videos of the user's own. A finished tape takes about 20 MB. 500 MB of the TV always stays free.

Copying over adb skips that step, so make the tape yourself (every frame must be a key frame):

    ffmpeg -i in.mp4 -t 60 -an -vf "fps=25,crop=ih*4/3:ih,scale=480:360" -c:v libx264 -g 1 -crf 26 -pix_fmt yuv420p tape.mp4

## Sharing and updating

Put the skin in a public GitHub repository of your own and [add it to the skin library](https://github.com/hertn/skinny-launcher-skins/issues/new?template=add-skin.yml). To update it, change it on GitHub and raise `version` in `skin.json`, for example from `"1.0"` to `"1.1"`. The library looks every night. TVs with Skinny Launcher 1.0.1 or later that got the skin from the library then show "Update available" in Settings. Without a higher `version` nobody is told. A `screenshot.jpg` next to `skin.json` (your skin on a TV, 16:9, up to 1920 dots wide and 1 MB) is shown in the library instead of a drawn picture.
