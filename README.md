# Death Cam Webhook

A RuneLite plugin that posts a video of your death straight to your own Discord webhook.
There is no server, account or extra software: your client records, encodes and uploads the clip itself.

## Setup

1. In Discord: channel settings > Integrations > Webhooks > New Webhook > Copy URL.
2. In RuneLite: open **Death Cam Webhook** settings and paste the URL.
3. Die.

By default you get the 10 seconds before the death and 4 seconds after, at 15 FPS and up to 1280 wide.

## How it works

1. While you're logged in, recent game frames are kept in memory as JPEGs. Nothing is written to disk.
2. When you die, the plugin waits for the "after" seconds, then encodes an MP4 in pure Java on a background thread.
3. If the file is over the upload limit it is encoded again at lower quality until it fits.
4. The MP4 is attached to a webhook message. Busy or failed uploads are tried up to four times.
   If they all fail, the clip is saved in the plugin's RuneLite data folder.

## Privacy

- Frames come from RuneLite's renderer, so only the game is recorded, never your desktop.
- Recording pauses on the bank PIN, bank PIN settings and welcome screens, and is off without a webhook URL.
- **The clip shows your chat box, private messages included.** Turn on **Black out chat box** to cover it.
  Private messages shown above the chat box (split private chat) are not covered.
- Anyone with your webhook URL can post to your channel. Treat it like a password.

## Development

Needs a JDK (11 or newer).

    ./gradlew test    # unit tests
    ./gradlew run     # RuneLite with the plugin loaded

## Credits

The H.264 encoder and MP4 writer are from [Death Recap](https://github.com/M4S4T0-V01D/death-recap).
Frame capture is adapted from [Death Replay](https://github.com/Mck166/death_replay).
Both are BSD 2-Clause; see THIRD-PARTY-NOTICES. The webhook behaviour is modelled on
[Dink](https://github.com/pajlads/DinkPlugin), but no Dink code is used.
