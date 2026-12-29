# Planked

A RuneLite plugin that posts a 3D replay of your death, with an insult on top, straight to your own Discord webhook.
There is no server, account or extra software: your client records, draws, encodes and uploads the clip itself.

![The end of a replay, with an insult and a death count](docs/replay.gif)

## Setup

1. In Discord: channel settings > Integrations > Webhooks > New Webhook > Copy URL.
2. In RuneLite: open **Planked** settings and paste the URL.
3. Die.

You get the 10 seconds before the death and up to 4 seconds after, as a 960x540 MP4 with your HP and Prayer
along the bottom. It ends early if you respawn, teleport or log out.

A second after you die, text appears along the top. If the clip ended early, its last moment is held long enough
to read it. Everything here is optional; for just the video, untick **Show an insult** and set the death count to
**Off**.

![Settings](docs/settings.png)

- **Insults** are picked at random from a built-in list. Write your own, one per line, to replace it.
- **Situational insults** react to how you died. Choose which situations count and how often to react. To write your
  own for a situation, start the line with its tag:

      [food] eat something, %USERNAME%

  | Tag | Used when |
  | --- | --- |
  | `[food]` | you had two or more pieces of food (or Saradomin brews) left |
  | `[prayer]` | you had no prayer points left, at level 43 or higher |
  | `[spec]` | your special attack was at 100% |
  | `[pvp]` | another player killed you, in the Wilderness or on a PvP world |
  | `[skull]` | you were skulled |
  | `[weak]` | the monster was less than half your combat level |
  | `[again]` | the same thing killed you last time |
  | `[soon]` | your last death was under 10 minutes ago |
  | `[streak]` | it was at least your third death today |

- **Death count** shows a line such as "Plank #3 today", for today, all time or both. It only knows about deaths that
  happened while the plugin was recording, and is kept per account in your RuneLite profile.

Insults can use `%USERNAME%`, `%KILLER%`, `%LEVEL%` (the killer's), `%FOOD%`, `%TODAY%` and `%TOTAL%`. The Discord
message can use `%USERNAME%`, `%KILLER%`, `%WORLD%`, `%TODAY%`, `%TOTAL%` and `%INSULT%`. The killer is a best guess:
whoever was attacking you at that moment.

Two commands for the game chat:

- `::planktest` posts a clip as if you had just died. It is not added to the death count.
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
- If a player kills you, `%KILLER%` in the insult or message is their name.
- Anyone with your webhook URL can post to your channel. Treat it like a password.

## Development

Needs a JDK (11 or newer).

    ./gradlew test    # unit tests
    ./gradlew run     # RuneLite with the plugin loaded

## Credits

- Recording and drawing: cut down from [HC Kill Cam](https://github.com/Dextiz/hcw-killcam) by SANDR,
  which includes RuneLite's cache readers and Creators Kit's palettes.
- H.264 encoder and MP4 writer: [Death Recap](https://github.com/M4S4T0-V01D/death-recap).

Planked is under the BSD 2-Clause [license](LICENSE), as are all of these; see [THIRD-PARTY-NOTICES](THIRD-PARTY-NOTICES). The webhook behaviour is modelled on
[Dink](https://github.com/pajlads/DinkPlugin), but no Dink code is used.
The icon is the plank from Old School RuneScape, © Jagex Ltd.
