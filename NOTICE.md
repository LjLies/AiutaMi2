# Licences and sources

## Code

AiutaMi is free software: you can redistribute it and/or modify it under the terms of the GNU
General Public License as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version. See [LICENSE](LICENSE).

The Gradle wrapper (`gradlew`, `gradlew.bat`, `gradle/wrapper/`) is part of Gradle, under the
Apache License 2.0. The app's libraries (AndroidX, Jetpack Compose, Material components and icons,
Kotlin) are under the Apache License 2.0 and are fetched at build time, not included here.

## Catalogue of emergency rooms

`app/src/main/assets/catalogue_osm.tsv` and `catalogue_live.tsv` are made by `tools/catalogue`
from:

- **OpenStreetMap**, © OpenStreetMap contributors, under the
  [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/)
  ([openstreetmap.org/copyright](https://www.openstreetmap.org/copyright)): all of the first file,
  and in the second the positions, addresses, phone numbers and websites of the rows that name an
  OpenStreetMap object in their last column;
- the lists of emergency rooms published by the live services in `app/src/main/java/…/regions`;
- `tools/catalogue/contacts.tsv`, phone numbers and websites looked up by hand on the sites of hospitals
  and health agencies, in Lombardy's
  [list of hospitals](https://www.dati.lombardia.it/resource/bxt2-8ckt.json) (CC0), in Wikidata (CC0) and,
  where it says so, in OpenStreetMap;
- the addresses in the Ministry of Health's
  [open data on hospital wards](https://www.dati.salute.gov.it/), under the
  [Italian Open Data License 2.0](https://www.dati.gov.it/iodl/2.0/), tidied up;
- the municipality boundaries of [openpolis/geojson-italy](https://github.com/openpolis/geojson-italy),
  derived from ISTAT's (CC BY), to tell which municipality each one is in.

These files are shared under the Open Database License.

## Other files

- `app/src/test/resources/live/` holds responses captured from the live services, some shortened,
  used as test fixtures. They belong to those services and aren't covered by this project's licence.
- `app/debug.keystore` is a throwaway debug signing key (password `android`), committed so that
  debug builds made anywhere can update each other. Release builds use a separate, private key.
- Names of regions, health services and hospitals are used only to say where data comes from and
  what it's about; AiutaMi isn't affiliated with any of them.
