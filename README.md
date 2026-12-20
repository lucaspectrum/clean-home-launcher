# Clean Home Launcher

A minimal, black-and-white home screen for Android, written from scratch in Kotlin with plain Android views. No libraries besides the Kotlin standard library, no tracking, no ads, no accounts.

It started as a personal launcher for a Fairphone 6 and is now settable enough for anyone to use.

## Features

**Home screen**
- Large clock with rolling digits and small seconds, seven clock styles, 12- or 24-hour time, five date formats
- Weather lines: place, condition and temperature, rain with a 0–3 dot rating, wind, humidity, the next sunrise or sunset
- Battery percent with two decimals while charging (they learn from earlier charges), and a battery bar
- A dock of up to six apps, with icon pack support
- Swipeable bottom pages: brightness slider, two app shortcuts (e.g. a wallet and a banking app), search, music controls, next alarm and calendar event
- Search for apps, plus a web search with a first and an optional second engine (swipe to switch). The engines come from a fixed list of real search engines: Google, Perplexity, DuckDuckGo, Bing, Ecosia, Brave Search, Startpage, ChatGPT.

**App gallery** (swipe up)
- All apps in eight categories (Contacts, Mobility, Finance, Travel, Games, Media, Tools, System), sorted by a first guess; press and hold to move an app or change its order
- A weather card at the top. Tap it for a full weather page with next hours, next days, sun and moon, wind, precipitation, and an optional water level chart for German gauges.

**Settings**
Every element can be switched on or off. The settings are ordered as the elements appear on the screen.

## Wallpaper

The launcher is designed for the wallpaper in [`wallpaper/mountain_peak_with_clouds.png`](wallpaper/mountain_peak_with_clouds.png) (3072 × 5504): a light sky at the top, a dark mountain peak and a band of clouds in the middle, and a dark lower part. The clock and weather sit on the light part, the dock, pages and search on the dark part.

It works best with this picture, but any wallpaper with similar proportions works: light at the top, dark at the bottom, with a clear dividing line between them. Set it in Android with a long press on the home screen → *Wallpaper & style*.

The picture was made with Google AI (it carries Google's C2PA content credentials).

## Requirements

- Android 13 (API 33) or newer
- To build: JDK 17 and the Android SDK with platform 37.2 (`compileSdk 37`). Gradle 9.6 comes with the wrapper.

## Build and install

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Then choose **Clean Home Launcher** as the home app in Android's settings (*Apps → Default apps → Home app*).

The application id is `app.fp6launcher` (`app.fp6launcher.debug` for debug builds). It was kept from the first version so that existing installs keep their settings.

## Permissions

The launcher works without any of them; each one only adds a feature. Location is asked for at the first start, the others from the settings or the page that needs them. Internet and network state are granted at install.

| Permission | Used for |
|---|---|
| Approximate location | Weather and the place name |
| Modify system settings | Brightness page |
| Notification access | Music page (what is playing, controls) |
| Calendar | Next event on the alarm and event page |
| Internet, network state | Weather and water level |

## Data and privacy

- The weather comes from [wttr.in](https://wttr.in) (data from WorldWeatherOnline). The phone's coordinates are rounded to two decimals (about 1 km) before they are sent.
- Water levels come from [PEGELONLINE](https://www.pegelonline.wsv.de) of the German Federal Waterways and Shipping Administration (WSV).
- Nothing else leaves the phone. There is no analytics, no crash reporting and no account.

## Credits

- Made by Luca, developed with [Claude Code](https://claude.com/claude-code) by Anthropic
- Weather: wttr.in, data from WorldWeatherOnline
- Water level: PEGELONLINE, Wasserstraßen- und Schifffahrtsverwaltung des Bundes (WSV)
- Category symbols: [Material Symbols](https://fonts.google.com/icons) by Google, Apache License 2.0 (see `LICENSES/Apache-2.0.txt`)
- All other icons are drawn for this project
- Wallpaper: made with Google AI

## License

[MIT](LICENSE) © 2026 Luca.

The category symbols in `app/src/main/res/drawable/ic_cat_*.xml` are Material Symbols by Google, licensed under the Apache License 2.0 (see [`LICENSES/Apache-2.0.txt`](LICENSES/Apache-2.0.txt)).
