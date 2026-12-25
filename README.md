# AiutaMi

The emergency rooms around you in Italy, how crowded they are and which way to go (Android,
English and Italian).

> In an emergency call 112. AiutaMi is an independent project, not affiliated with any region,
> health service or hospital, and gives no medical advice.

<p>
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="24%" alt="Emergency rooms nearby, by distance">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="24%" alt="People waiting and in care, by triage code">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="24%" alt="Sorted by best balance of distance and crowding">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="24%" alt="An emergency room in Milan, in the dark theme">
</p>

## Installing

- **F-Droid:** add the [LjL-Droid](https://github.com/LjLies/LjL-Droid) repository by opening
  [this link](https://fdroid.link/#https://ljlies.github.io/LjL-Droid/repo?fingerprint=A54E24739F3816E0BDD8DCBF87FB3B72E744462E4E4E8DE1A5914713F6190DE0)
  on the phone.
- **APK:** download `AiutaMi-<version>.apk` from the
  [releases](https://github.com/LjLies/AiutaMi2/releases).

Android 8.0 or later is needed.

## Using it

The list starts from the closest emergency room, and ends where there's enough to choose from: 10 km
in a large city, up to 60 where they are sparse. **More distant** at the end adds further ones, and **Nearby** goes back to the
start. The magnifying glass searches all of Italy by hospital
or town. On each one:

- **the arrow** turns with the phone to point at it; tap it to go there with your navigation app. The
  address, in an open card, does the same;
- **the bar, the percentage and the coloured label** say how crowded it is: 100% is an overcrowded
  emergency room, and there can be more. With ≈ it's the app's own estimate;
- **grey figures** are older than they should be: 45 minutes or an hour and a half, depending on how often
  the service updates. A strip says how old, in red when they are too old to go by;
- **the star** adds it to Bookmarks, the first of the buttons above the list;
- **tap the card** to see how many people are waiting and in care for each triage code, notices such
  as closures, the address, the phone number and the hospital's website;
- **"Less crowded (57%), at 1.4 km"**: one further down the list, near enough to be worth the way. Tap
  it to jump there and open its card; Back returns to the one you came from.

**Are you the patient?** The app asks this as you set off to an emergency room, or call 112 or 118 from it. In
Settings it can also take it for granted, or never ask. If you are, and this is your phone, on arrival a
notification opens the emergency info kept in Android (allergies, medications, blood type, contacts), without
unlocking the phone, and a voice says in Italian, loudly and once, that it's there. The notification can repeat
that, if you need to call the staff's attention, and stays until you leave the hospital, for three days at most.
Swiped away, it comes back, unless a check of your position says that you've left. To remove it before, open
the app. A strip there also says when this is on, and cancels it.

You have arrived after a minute and a half near the emergency room you chose, or standing still at any other.
If you then move on from another one, the one you chose still counts.
Fill in the info beforehand and try it all from Settings. There you can also give Android's permission for
full-screen notifications, best done in advance: with it, the screen of a locked phone turns on and the info opens
by itself. Without it, whether the screen turns on depends on Android's settings for notifications, and the
notification is there to tap. The app says so while the permission is missing. All this only
appears on phones that have Android's own emergency info screen.

**Health cards**, in Settings, reads Italian health cards (TS-CNS) over NFC: hold one against the back of the
phone, on any of the app's screens, or with the app closed to open it. Its holder's name, codice fiscale, date
of birth, card number and expiry date stay in the app for when the card isn't at hand. You can add the family
doctor's name and phone numbers. The page asks for your fingerprint or the phone's PIN; once there's a card, it
also opens from **112 Emergency**. If you say that a card is yours, the notification on arrival opens a page
with the card and a button for the medical info, without unlocking the phone. What the staff see there is in
Italian, whatever the app's language. Trying it out from Settings shows an invented card.

**Best balance** sorts by distance and crowding together. In Settings you say how many more kilometres
you'd travel to find an empty emergency room instead of a full one: 5, 10, 20, or as many as suit how far
apart they are where you are; the less crowded ones
in between are worth a proportional part of that.

**General** and **Specialised** show or hide each sort. Specialised ones (paediatric, obstetric, eyes…)
have a lighter card among the others, unless you pick their speciality or hide the general ones.

**112 Emergency** opens a page with whom to call in Italy, and for what.

The app follows the phone's language; Settings → Language changes it, and so does the
system's "App languages" page on Android 13 and later.

## Where there is live data

| Where | Crowding | People by triage code |
| --- | --- | --- |
| Lombardy | index | waiting, in care |
| Liguria | index | waiting, in care |
| Provinces of Palermo and Trapani | index | waiting, in care, under observation |
| Fatebenefratelli hospitals of Naples and Benevento | index | waiting, in care |
| Lazio | estimated | waiting, in care, under observation |
| Veneto | estimated | waiting, in care |
| Friuli Venezia Giulia | estimated | waiting, in care |
| Province of Bologna | estimated, sometimes index | waiting, in care, under observation |
| Romagna, province of Ferrara | estimated | waiting, in care |
| Florence, Empoli, Prato, Pistoia (not Careggi and Meyer) | estimated | waiting, in care, under observation |
| Provinces of Arezzo, Grosseto and Siena | estimated | total |
| University hospital of Siena | estimated | waiting, in care |
| Provinces of Teramo and Pescara | estimated | waiting, in care |
| Provinces of L'Aquila and Chieti | estimated | waiting; total in care |
| Molise (public hospitals) | estimated | waiting, in care, under observation |
| Puglia (public hospitals) | estimated | waiting, in care |
| Province of Messina (not the city) | estimated | waiting, in care |
| Sardinia | estimated | waiting, in care |
| Trentino | estimated | waiting, in care, under observation |
| South Tyrol | estimated | total |
| Aosta Valley | estimated | waiting, in care |
| Vercelli and Borgosesia ¹ | estimated | waiting, in care |
| Hospital of Caserta | estimated | in care |
| Province of Cosenza ¹ (some hospitals) | estimated | waiting, in care |

¹ Through [prontosoccorsi.it](https://prontosoccorsi.it/), an independent site that collects what health
services publish.

Lombardy's index needs credentials that aren't in this repository ([docs/REGIONS.md](docs/REGIONS.md)).
A build made without them gets the number of people from prontosoccorsi.it and estimates the crowding, and
so does any build while the region's service doesn't answer. The index, notices and closures are
missing then.

The other services have the same backup when they don't answer, except those of Arezzo, Grosseto,
Siena, Abruzzo, Molise, Puglia, Messina and Sardinia.

Many of the services don't answer outside Italy.

Elsewhere the app shows where the emergency rooms are, from a catalogue it carries, made mostly from
OpenStreetMap.

The catalogue works without a network everywhere. It has the address of most emergency rooms, and the phone
number of nearly all of them, usually the hospital's switchboard.

## Good to know

- **Crowding is a rough guide.** Regions measure it differently, and the app puts them on one scale,
  that of the NEDOCS index, where 200 is 100%. Where there's no index, the estimate comes from the number of people
  alone: compared with Lombardy's index, it gives the right level 6 or 7 times in 10.
- **Being crowded says little about your own wait**, which depends on how urgent your case is.
- **The catalogue can be wrong**: an emergency room may be missing, closed, or only open by day.
- **Live data comes from the services' public websites and systems**, which aren't all meant for other
  apps. It can be late or wrong, or stop working.
- **Distances are straight lines**: the way there is longer, and the app doesn't know the traffic.
- **Permissions:** location, to find what's near; it stays on the phone. Live services are asked for a
  whole region or province at a time (in Lombardy, also for each emergency room you see in the
  list), which tells them roughly which area you're interested in. Lazio's data comes from Microsoft's
  servers (Power BI), and some from prontosoccorsi.it, also when a service doesn't answer. The navigation app you open gets the
  emergency room's position.
- **Medical info on arrival** uses your precise location, also while the app isn't on screen, until you
  arrive, you cancel it or four hours pass, and notifications to open the info. After that it checks now and
  then, without GPS, whether you've left the hospital, and with GPS for a moment if you swipe the notification away. AiutaMi can't read
  the info, or tell whether it's filled in. Whoever holds the phone can see it, as from the lock screen's
  emergency button.
- **Health cards** are read without their PIN, which the app never asks for, and only if they can be read without
  contact: older ones can't. They are kept encrypted on the phone, with a key in its secure hardware, and
  aren't in backups, so on a new phone you scan them again. What the app shows isn't a valid health card.

## Building

See [docs/BUILDING.md](docs/BUILDING.md), and [docs/REGIONS.md](docs/REGIONS.md) to add live data for
another place.

## Licence

GNU General Public License v3.0 or later. The catalogue is derived from OpenStreetMap, © OpenStreetMap
contributors, under the Open Database License: see [NOTICE.md](NOTICE.md).
