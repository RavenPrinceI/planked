# Death Cam Webhook

RuneLite plugins that post a video of your death straight to your own Discord webhook.
There is no server, account or extra software: your client records, encodes and uploads the clip itself.

There are two versions in here, so you can compare them:

| | Death Cam Webhook | Death Cam 3D |
|---|---|---|
| What it records | Screenshots of the game, all the time you're logged in | Positions, animations, hits and so on, as plain data |
| What you get | Exactly what you saw, interface included | The scene redrawn from the game's models, with HP and Prayer |
| Work while you play | Reads the screen back from the graphics card many times a second | Notes down what changed |
| Work after a death | Encodes the video | Loads models (can hitch briefly), draws and encodes the video |
| Clip | 10 s before and 4 s after by default, up to 1280 wide, 15 FPS | 10 s before and up to 4 s after, 960x540, 25 FPS by default |

## Setup

1. In Discord: channel settings > Integrations > Webhooks > New Webhook > Copy URL.
2. In RuneLite: turn on **Death Cam Webhook** or **Death Cam 3D** and paste the URL in its settings.
   Each has its own settings. With both on, you get two posts per death.
3. Die.

## Comparing them

Turn on one at a time, then in the game chat:

- `::deathcamperf` shows how much time the plugin has taken from the game since you last asked.
  Run it once to reset, play for a few minutes, then run it again.
- `::deathcamtest` posts a clip as if you had just died.

## How it works

1. While you're logged in, the last few seconds are kept in memory. Nothing is written to disk.
2. After a death, the clip is turned into an MP4 in pure Java on a background thread.
   Death Cam 3D first loads the models it needs from the game's cache, in small steps on the game thread.
3. If the file is over the upload limit it is encoded again at lower quality until it fits.
4. The MP4 is attached to a webhook message. Busy or failed uploads are tried up to four times.
   If they all fail, the clip is saved in the plugin's RuneLite data folder.

The 3D clip is a reconstruction: it has no inventory, chat box or other interface, and unusual effects may be
missing or look different. It ends early if you respawn, teleport or log out.

## Changes

**0.2.1**

- A death that the game reports twice no longer posts a second clip.
- Death Cam 3D: a death first reported after the respawn now shows the fight, not Death's Office.
- Death Cam 3D: a map load in the last 10 seconds no longer cuts off the start of the clip.
- Death Cam 3D: scenery that won't load is left out after 3 seconds without progress.

## Privacy

- Neither version records your desktop. Both are off without a webhook URL.
- Death Cam Webhook pauses on the bank PIN, bank PIN settings and welcome screens.
- **Its clips show your chat box, private messages included.** Turn on **Black out chat box** to cover it.
  Private messages shown above the chat box (split private chat) are not covered.
- Anyone with your webhook URL can post to your channel. Treat it like a password.

## Development

Needs a JDK (11 or newer).

    ./gradlew test    # unit tests
    ./gradlew run     # RuneLite with both plugins loaded

## Credits

- 3D recording and drawing: cut down from [HC Kill Cam](https://github.com/Dextiz/hcw-killcam) by SANDR,
  which includes RuneLite's cache readers and Creators Kit's palettes.
- H.264 encoder and MP4 writer: [Death Recap](https://github.com/M4S4T0-V01D/death-recap).
- Screen capture: adapted from [Death Replay](https://github.com/Mck166/death_replay).

All are BSD 2-Clause; see THIRD-PARTY-NOTICES. The webhook behaviour is modelled on
[Dink](https://github.com/pajlads/DinkPlugin), but no Dink code is used.
