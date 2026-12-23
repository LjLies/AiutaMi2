# Live data, region by region

Everything the app knows about a live service is in one file in
[`regions/`](../app/src/main/java/io/github/ljlies/aiutami/regions). The rest of the app only sees the
[`Region`](../app/src/main/java/io/github/ljlies/aiutami/regions/Region.kt) interface, so regions can
differ in how they are asked, which triage codes they use, what they count and how they
measure crowding.

## Adding one

1. Write an `object` that implements `Region`. `Trentino.kt` is a short one to start from; `Lombardia.kt`
   has a sign-in and a request for each emergency room, `Veneto.kt` a web page split by province.
   - `id` goes in the facilities' keys and in people's bookmarks: don't change it later.
   - `fetch` returns every emergency room with a `Reading`. Leave out what the service doesn't say:
     a name, position or address missing there is taken from the catalogue.
   - **Triage codes:** use `NationalTriage`, or make your own `TriageCode`s as `AltoAdige.kt` does.
     A new colour or meaning also needs its name in `FacilityCard.kt` and `strings.xml`.
   - **Counts:** `waiting`, `treated` and `observed` where the service tells them apart, `present` where
     it doesn't.
   - **Crowding:** turn the service's own index into the app's scale (0 empty, 50 crowded, 140 very
     crowded, 200 extremely crowded), with the index as published in `reported`. If it has none, use
     `Estimate.of`.
   - **Age:** if the service updates every few minutes, lower `aging`, so that data left behind is marked sooner.
   - **Beds:** `leaving` is for people who have been seen and wait for a bed or a transfer.
   - If the answer isn't what you expect, throw (`Read.unexpected`), so the app says that live data
     is unavailable instead of showing wrong figures.
2. Add it to the list in `Regions`.
3. Add its emergency rooms to the catalogue (below), so that they show at once and offline.
4. Keep an answer of the service in `app/src/test/resources/live/` and test the parser in
   `RegionsTest`. `./gradlew testDebugUnitTest --tests '*LiveTest*' -Plive` asks the real services.
5. Add it to the table in the README and to the store texts.

## Through prontosoccorsi.it

[prontosoccorsi.it](https://prontosoccorsi.it/) is an independent site that collects what
18 areas publish and offers it as a [public JSON API](https://prontosoccorsi.it/llms.txt). Its `robots.txt` asks
crawlers to stay out of `/api/`, so don't harvest it: the app only asks for the area being looked at.
`ProntoSoccorsi.kt` uses it for:

- **areas whose own service hasn't been seen answering** (Cosenza) or gives
  more than an app should fetch (Vercelli). To replace one with a plugin of its own, remove it from
  `ProntoSoccorsi.areas`; bookmarks find their emergency room again by its place;
- **every other area it has, while its own service doesn't answer** or leaves out a hospital, and Lombardy
  without credentials. `Backup.kt` has tables from the site's ids to each service's. `ToscanaSudEst`,
  `Siena`, `Teramo`, `Pescara`, `Abruzzo`, `Molise`, `Puglia`, `Messina` and `Sardegna` have no backup. After a failure the service is left alone for five minutes.

The services come first because they are fresher and say more. `LiveTest` prints the two side by side. The site also
has Catanzaro, but stuck at 16 November 2026.

## Only from Italy

`Friuli`, `Siena`, `Teramo`, `Pescara`, `Abruzzo`, `Molise`, `Caserta`, `Puglia`, `Messina` and `Sardegna` don't
answer outside Italy, so `LiveTest` fails for them there, on GitHub too. They were written from answers of 23 December
2026, asked from Italy. Also worth a look from there: Cosenza (aspcs.it/ps) and Catanzaro (aocz.it,
whose certificate had expired).

Two servers, ASL 2 Abruzzo's and Molise's, leave out the certificate that links their own to a trusted one.
Browsers fetch it, Android doesn't: the app carries both in `res/raw` and names the servers in
`res/xml/network_security.xml`. If a server changes its certificate's issuer, that has to follow.

## Others

[emergency-room-italy-api](https://github.com/maxgallo/emergency-room-italy-api) lists more,
and so do [prontosoccorsi.it](https://prontosoccorsi.it/) and [mappasalute.it](https://mappasalute.it/fonti/).

Left out on purpose:

- Vercelli and Borgosesia (psmonitor-verc.hitech-sanita.it): it answers with one record per patient,
  with the time of arrival and what was done to them, which is more than an app should go and fetch.
  The app gets the totals from prontosoccorsi.it.
- The hospitals of Turin (listeps.cittadellasalute.to.it): the page is there, with no figures in it.
- Lazio's data set on dati.lazio.it: it stopped in July 2021. `Lazio.kt` uses the region's Power BI report.

## Lombardy's credentials

Lombardy's service answers its own app, SALUTILE Pronto Soccorso, which identifies itself with
client credentials (an OAuth `client_credentials` grant; no person's account is involved). They belong to the
region, so they aren't in this repository. The build takes them, as the base64 text that follows
`Basic ` in the sign-in request:

- from `lombardyClient=…` in `~/.gradle/gradle.properties`, or
- from the environment variable `LOMBARDY_CLIENT`; on GitHub, from the Actions secret of that name.

Without them the app builds and works, with estimates from prontosoccorsi.it for Lombardy.

## The catalogue

`tools/catalogue` makes `catalogue_live.tsv` (what the live services list) and `catalogue_osm.tsv`
(OpenStreetMap's emergency rooms everywhere else):

```bash
LOMBARDY_CLIENT=… python3 tools/catalogue/fetch.py /tmp/catalogue
```

```bash
python3 tools/catalogue/build.py /tmp/catalogue app/src/main/assets
```

It prints what it left out and what it couldn't place. At run time live data always wins over it, and
an emergency room that only the live service knows is added.

Phone numbers and hospitals' websites come from `tools/catalogue/contacts.tsv` first, then from the live
services' lists, then from OpenStreetMap. That file is kept by hand: add a line with the emergency room's key
(first column of the catalogue), the number, the hospital's page if it has one, and where you found the
number, then run `build.py` again. Prefer the hospital's switchboard, from its own or its agency's site.
Street addresses missing elsewhere come from the Ministry of Health's list, in towns with one public hospital.

OpenStreetMap doesn't say of every hospital that it has an emergency room. Those that are missing for this
reason go in `ADDED` in `build.py`, with a line in `contacts.tsv`; those that have lost theirs go in `NO_LONGER`.
