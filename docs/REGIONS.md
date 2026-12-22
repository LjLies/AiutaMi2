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
   - If the answer isn't what you expect, throw (`Read.unexpected`), so the app says that live data
     is unavailable instead of showing wrong figures.
2. Add it to the list in `Regions`.
3. Add its emergency rooms to the catalogue (below), so that they show at once and offline.
4. Keep an answer of the service in `app/src/test/resources/live/` and test the parser in
   `RegionsTest`. `./gradlew testDebugUnitTest --tests '*LiveTest*' -Plive` asks the real services.
5. Add it to the table in the README and to the store texts.

Services that were tried and didn't answer from outside Italy, so may be worth another look from there:
Friuli Venezia Giulia (servizionline.sanita.fvg.it/psonline), Puglia (sanita.puglia.it), Abruzzo's
ASLs, Caserta, Messina, Vercelli and Siena's hospital.
[emergency-room-italy-api](https://github.com/maxgallo/emergency-room-italy-api) lists more.

## Lombardy's credentials

Lombardy's service answers its own app, SALUTILE Pronto Soccorso, which identifies itself with
client credentials (an OAuth `client_credentials` grant; no person's account is involved). They belong to the
region, so they aren't in this repository. The build takes them, as the base64 text that follows
`Basic ` in the sign-in request:

- from `lombardyClient=…` in `~/.gradle/gradle.properties`, or
- from the environment variable `LOMBARDY_CLIENT`; on GitHub, from the Actions secret of that name.

Without them the app builds and works, with no live data for Lombardy.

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
