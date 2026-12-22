# AiutaMi

The emergency rooms around you in Italy, how crowded they are and which way to go (Android,
English and Italian).

> In an emergency call 112. AiutaMi is an independent project, not affiliated with any region,
> health service or hospital, and gives no medical advice.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="24%" alt="Emergency rooms nearby, by distance">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="24%" alt="People waiting and in care, by triage code">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="24%" alt="Sorted by best balance of distance and crowding">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="24%" alt="An emergency room in Trentino, in the dark theme">
</p>

## Installing

- **F-Droid:** add the [LjL-Droid](https://github.com/LjLies/LjL-Droid) repository by opening
  [this link](https://fdroid.link/#https://ljlies.github.io/LjL-Droid/repo?fingerprint=A54E24739F3816E0BDD8DCBF87FB3B72E744462E4E4E8DE1A5914713F6190DE0)
  on the phone.
- **APK:** download `AiutaMi-<version>.apk` from the
  [releases](https://github.com/LjLies/AiutaMi2/releases).

Android 8.0 or later is needed.

## Using it

**Nearby** lists the emergency rooms by distance. On each one:

- **the arrow** turns with the phone to point at it; tap it to go there with your navigation app;
- **the coloured label and bar** say how crowded it is. With ≈ it's the app's own estimate;
- **the star** keeps it in Bookmarks;
- **tap the card** to see how many people are waiting and in care for each triage code, notices such
  as closures, the address and the phone number;
- **"Crowded, about 5 min further"** and the like: a less crowded one further down the list, near
  enough to be worth the way. Tap it to jump there.

**Best balance** sorts the closest 40 by travel time and crowding together. In Settings you say how
many more minutes you'd travel to find an empty emergency room instead of a full one (10, 20 or 35);
the less crowded ones in between are worth a proportional part of that.

**General** and **Specialised** show or hide each sort. Specialised ones (paediatric, obstetric, eyes…)
are smaller among the others, unless you pick their speciality or hide the general ones. The magnifying glass
searches all of Italy by hospital or town.

The app follows the phone's language; Settings → Language changes it, and so does the
system's "App languages" page on Android 13 and later.

## Where there is live data

| Where | Crowding | People by triage code |
| --- | --- | --- |
| Lombardy | index | waiting, in care |
| Liguria | index | waiting, in care |
| Palermo, five hospitals of the ASP | index | waiting, in care, under observation |
| Veneto | estimated | waiting, in care |
| Trentino | estimated | waiting, in care, under observation |
| South Tyrol | estimated | total |
| Provinces of Arezzo, Grosseto and Siena | estimated | total |

Lombardy's needs credentials that aren't in this repository, so a build made without them has no
live data there: see [docs/REGIONS.md](docs/REGIONS.md).

Elsewhere the app shows where the emergency rooms are, from a catalogue it carries, made from
OpenStreetMap.

## Good to know

- **Crowding is a rough guide.** Regions measure it differently, and the app puts them on one scale
  modelled on Lombardy's index. Where there's no index, the estimate comes from the number of people
  alone: compared with Lombardy's index, it gives the right level 7 times in 10.
- **Being crowded says little about your own wait**, which depends on how urgent your case is.
- **The catalogue can be wrong**: an emergency room may be missing, closed, or only open by day.
- **Live data comes from the services' public websites and systems**, which aren't all meant for other
  apps. It can be late or wrong, or stop working.
- **Distances are straight lines** and times a guess from them, without looking at roads or traffic.
- **Permissions:** location, to find what's near; it stays on the phone. Live services are asked for a
  whole region or province at a time (in Lombardy, also for each emergency room you open), which
  tells them roughly which area you're interested in. The navigation app you open gets the
  emergency room's position.

## Building

See [docs/BUILDING.md](docs/BUILDING.md), and [docs/REGIONS.md](docs/REGIONS.md) to add live data for
another place.

## Licence

GNU General Public License v3.0 or later. The catalogue is derived from OpenStreetMap, © OpenStreetMap
contributors, under the Open Database License: see [NOTICE.md](NOTICE.md).
