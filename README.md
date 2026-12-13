# Now Playing Clock

A [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) plugin that shows the time, the date and the battery level at the top of the screen, centered, over full-screen Now Playing.

<p align="center">
  <img src="assets/icon.png" alt="Now Playing Clock icon" width="128">
</p>

## What it does

- Draws one line of text at the top of the screen: time, date and battery level, in a single font, size and color.
- Can be shown only while full-screen Now Playing is on screen, or all the time.
- Two looks: a rounded chip with a background, or floating text with a light shadow and no background.
- Switches to a smaller text size by itself while Now Playing shows the lyrics or the queue.
- Touches go straight through the bar, so it never gets in the way.

## Requirements

Kiosk Satellite 2026.12.16 or newer.

## Settings

| Group | Setting | Default | What it does |
| --- | --- | --- | --- |
| Display | Show the bar | Only during Now Playing | Show the bar only during Now Playing, or always. |
| Time | Show time | On | Show the time. |
| Time | 24-hour format | On | Turn off for a 12-hour clock with AM/PM. |
| Date | Show date | Off | Show the date after the time. |
| Date | Date format | Short | Short (Sat 12 Dec), Long (Saturday 12 December), Long with year, Numeric (12/12/2026) or Numeric short (12/12). Day and month names follow the device language. |
| Battery | Show battery level | On | Show the battery level at the end of the bar, with "(charging)" while plugged in. |
| Style | Floating text | Off | Remove the background. The text floats over the screen with a light shadow. |
| Style | Text color | White | Color of the time, date and battery text. |
| Text size | Text size without lyrics | 48 sp | Text size when Now Playing shows neither the lyrics nor the queue. |
| Text size | Text size with lyrics or queue | 16 sp | Text size while the lyrics or the queue show. |

## Permissions and privacy

- `overlay`: draws the bar over the dashboard and Now Playing.
- `host.read`: reads whether Now Playing is on screen and whether it shows the lyrics or the queue.

The plugin makes no network requests and sends no data anywhere. It reads the battery level from Android and the time from the device clock. It does not store anything.

## Installation

### Community Plugins (Recommended)

Now Playing Clock is listed in [Community Plugins](https://kiosksatellite.com/plugins/). Use the button below to open it in your Kiosk Satellite and install it.

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=mrgrlscz/ks-now-playing-clock)

Or search for `Now Playing Clock` in **Settings > Plugin Manager > Browse plugins** in Kiosk Satellite.

### Manual

1. Open **Settings > Plugin Manager** in Kiosk Satellite and turn on **Enable Plugins**.
2. Choose **Add plugin**, paste `https://github.com/mrgrlscz/ks-now-playing-clock` and choose **Preview**.
3. Review the plugin and choose **Trust and install**.

## License

Apache License 2.0. See [LICENSE](LICENSE).
