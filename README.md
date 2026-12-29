# Planked

A RuneLite plugin that posts a 3D replay of your death, with an insult on top, straight to your own Discord webhook.
There is no server, account or extra software: your client records, draws, encodes and uploads the clip itself.

## Setup

1. In Discord: channel settings > Integrations > Webhooks > New Webhook > Copy URL.
2. In RuneLite: open **Planked** settings and paste the URL.
3. Die.

You get the 10 seconds before the death and up to 4 seconds after, as a 960x540 MP4 with your HP and Prayer
along the bottom. It ends early if you respawn, teleport or log out.

A second after you die, a random insult appears along the top. If the clip ended early, its last moment is held long
enough to read it. In the settings you can turn insults off, or write your own, one per line, to replace the
built-in ones. `%USERNAME%` and `%KILLER%` are filled in.

Two commands for the game chat:

- `::planktest` posts a clip as if you had just died.
- `::plankperf` shows how much time the plugin has taken from the game since you last asked.

## How it works

1. While you're logged in, the last 10 seconds are kept in memory as plain data: positions, animations, hits
   and so on. Nothing is filmed, and nothing is written to disk.
2. After a death, the models are loaded from the game's cache in small steps on the game thread. The first time,
   this can make the game hitch briefly.
3. The scene is drawn again and encoded as an MP4, in pure Java on a background thread.
   If the file is over the upload limit it is encoded again at lower quality until it fits.
4. The MP4 is attached to a webhook message. Busy or failed uploads are tried up to four times.
   If they all fail, the clip is saved in the plugin's RuneLite data folder.

The clip is a reconstruction, so it has no inventory, chat box or other interface. Unusual effects may be missing
or look different, and scenery that won't load is left out.

## Privacy

- Nothing is recorded without a webhook URL.
- Your screen, chat and other windows are never recorded. Nearby players' characters can appear, without names.
- Anyone with your webhook URL can post to your channel. Treat it like a password.

## Development

Needs a JDK (11 or newer).

    ./gradlew test    # unit tests
    ./gradlew run     # RuneLite with the plugin loaded

## Credits

- Recording and drawing: cut down from [HC Kill Cam](https://github.com/Dextiz/hcw-killcam) by SANDR,
  which includes RuneLite's cache readers and Creators Kit's palettes.
- H.264 encoder and MP4 writer: [Death Recap](https://github.com/M4S4T0-V01D/death-recap).

All are BSD 2-Clause; see THIRD-PARTY-NOTICES. The webhook behaviour is modelled on
[Dink](https://github.com/pajlads/DinkPlugin), but no Dink code is used.
