# Camera Quick Actions

A [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) plugin that adds up to four round buttons over the camera views. Each button runs an action you choose, such as a Home Assistant service or script, and can follow a Home Assistant entity.

<p align="center">
  <img src="assets/icon.png" alt="Now Playing Clock icon" width="128">
</p>

## What it does

- Shows round buttons in a corner of every camera view, and nowhere else. On any other view the buttons are gone and never catch a touch.
- Each button runs the action you pick, with the same chooser as Gestures: a Home Assistant service or script, a dashboard view and more.
- A button can follow an entity. It takes the entity's icon, or an icon you choose, and colors itself from the entity's state.
- Colors by state: give each state of the entity a color (closed, open, locked, alarm and so on), plus a default color.
- Hold to run: a button can ask for a press and hold, to avoid opening a gate by accident.
- After an action, the button turns green, or red if it failed, for one second.

## Requirements

Kiosk Satellite 2026.12.16 or newer.

## Settings

| Group | Setting | Default | What it does |
| --- | --- | --- | --- |
| Buttons | Entity to follow | none | The entity the button follows. Its icon and state drive the button. |
| Buttons | Name | none | A name for the button in the settings list, shown under the entity. |
| Buttons | Icon | none | An icon for the button. Empty uses the entity's icon. |
| Buttons | Action | none | The action to run. |
| Buttons | Hold to run | Off | Run the action only after a press and hold. |
| Buttons | Use a default color | Off | Color the button with the default color when no state color matches. |
| Buttons | Colors by state | none | A color for each state of the entity. The first row that matches wins. Several states can share a row, separated by commas. |
| Layout | Button size | 60 dp | Diameter of the buttons. The icon grows with them. |
| Layout | Position | Top left | Which corner of the camera view the buttons sit in. |
| Layout | Orientation | Horizontal | Buttons in a row or in a column. |

Without colors set, a button follows the theme: the accent color while its entity is on, open or unlocked, and a neutral color otherwise.

## Known limits

- If you change the **orientation** while a camera view is open, the buttons may draw wrongly on some devices. Changing the size or the position, or leaving the camera view and coming back, fixes it.
- Kiosk Satellite shows its own confirmation toast when a Home Assistant action runs. The plugin cannot hide it.

## Permissions and privacy

- `overlay`: draws the buttons over the camera views.
- `host.read`: reads which view is on screen and the state of the entities your buttons follow.
- `host.control`: runs the actions you chose.

The plugin makes no network requests and sends no data anywhere. It runs only the actions you pick in its settings and stores nothing.

## Credits

The idea comes from the doorbell buttons of [ks-reolink-doorbell-intercom](https://github.com/patrick11994/ks-reolink-doorbell-intercom). This plugin is a separate project and is not affiliated with it.

## Installation

### Community Plugins (Recommended)

Camera Quick Actions is listed in [Community Plugins](https://kiosksatellite.com/plugins/). Use the button below to open it in your Kiosk Satellite and install it.

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=mrgrlscz/ks-camera-quick-actions)

Or search for `Camera Quick Actions` in **Settings > Plugin Manager > Browse plugins** in Kiosk Satellite.

### Manual

1. Open **Settings > Plugin Manager** in Kiosk Satellite and turn on **Enable Plugins**.
2. Choose **Add plugin**, paste `https://github.com/mrgrlscz/ks-camera-quick-actions` and choose **Preview**.
3. Review the plugin and choose **Trust and install**.

## License

Apache License 2.0. See [LICENSE](LICENSE).
