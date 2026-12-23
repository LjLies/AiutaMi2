#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 LjL
# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds the offline catalogue from what fetch.py downloaded.

    python3 fetch.py DIR && python3 build.py DIR ../../app/src/main/assets

Writes catalogue_osm.tsv (from OpenStreetMap, ODbL) and catalogue_live.tsv (the emergency rooms
that the live services list). Columns: key, name, kinds, lat, lon, address, municipality, province,
phone. A live service's emergency room is left out of the OpenStreetMap file. Where a service gives
no coordinates, they are OpenStreetMap's, and catalogue_live.tsv says so in a last column.
"""

import html
import json
import os
import re
import sys

import osm

# The live services that list every emergency room of their area: what only OpenStreetMap has there
# is a closed one, a clinic, or a duplicate. Region or province codes, by ISTAT. (Veneto's service
# lacks some that are open, such as Legnago's and Este's.)
COMPLETE_REGIONS = {"02", "03", "07", "12"}
COMPLETE_PROVINCES = {"021", "022", "067"}

# Services that give no coordinates: the municipality of each of their emergency rooms
TRENTINO = {"001": "Trento", "004": "Borgo Valsugana", "005": "Cles", "006": "Rovereto", "007": "Tione di Trento", "010": "Arco", "014": "Cavalese"}
ALTO_ADIGE = {"041001": "Bolzano", "041002": "Merano", "041004": "Bressanone", "041005": "Brunico", "041006": "Vipiteno", "041007": "San Candido", "041011": "Silandro"}
TOSCANA_SUD_EST = {
    "Casentino Bibbiena": "Bibbiena", "La Fratta Cortona": "Cortona", "La Gruccia Montevarchi": "Montevarchi", "San Donato Arezzo": "Arezzo",
    "Sansepolcro": "Sansepolcro", "Castel del Piano": "Castel del Piano", "F. Petruccioli Pitigliano": "Pitigliano", "Misericordia Grosseto": "Grosseto",
    "S. Andrea Massa Marittima": "Massa Marittima", "S. Giovanni di Dio Orbetello": "Orbetello", "Abbadia San Salvatore": "Abbadia San Salvatore",
    "Campostaggia": "Poggibonsi", "Nottola": "Montepulciano",
}
# Those that also have several in a town: key, name (or OpenStreetMap's), town, what tells it apart, kinds
OTHERS = [
    ("valledaosta:parini", "Ospedale Umberto Parini", "Aosta", "parini", "GENERAL"),
    ("romagna:114-RA", "", "Ravenna", "croci", "GENERAL"),
    ("romagna:114-FA", "", "Faenza", "", "GENERAL"),
    ("romagna:114-LU", "", "Lugo", "", "GENERAL"),
    ("romagna:114-FO", "", "Forl\u00ec", "morgagni|pierantoni", "GENERAL"),
    ("romagna:114-CE", "", "Cesena", "bufalini", "GENERAL"),
    ("romagna:114-RN", "", "Rimini", "infermi", "GENERAL"),
    ("romagna:114-RC", "", "Riccione", "ceccarini", "GENERAL"),
    ("ferrara:cona", "Ospedale di Cona (Arcispedale Sant'Anna)", "Ferrara", "cona|sant'anna", "GENERAL"),
    ("ferrara:argenta", "", "Argenta", "", "GENERAL"),
    ("ferrara:delta", "Ospedale del Delta", "Lagosanto", "", "GENERAL"),
    ("ferrara:cento", "", "Cento", "", "GENERAL"),
    ("toscanacentro:Ospedale San Jacopo", "Ospedale San Jacopo", "Pistoia", "jacopo", "GENERAL"),
    ("toscanacentro:L.Pacini S.Marcello P.se", "", "San Marcello Piteglio", "", "GENERAL"),
    ("toscanacentro:SS. Cosimo e Damiano Pescia", "Ospedale Santi Cosma e Damiano", "Pescia", "", "GENERAL"),
    ("toscanacentro:Nuovo Ospedale di Prato S.Stefano", "", "Prato", "stefano", "GENERAL"),
    ("toscanacentro:Nuovo Ospedale Borgo S.Lorenzo", "Ospedale del Mugello", "Borgo San Lorenzo", "", "GENERAL"),
    ("toscanacentro:S.M. Annunziata Bagno a Ripoli", "", "Bagno a Ripoli", "annunziata", "GENERAL"),
    ("toscanacentro:S. Maria Nuova Firenze", "Ospedale Santa Maria Nuova", "Firenze", "maria nuova", "GENERAL"),
    ("toscanacentro:S.Giovanni Di Dio-Torregalli", "", "Firenze", "giovanni di dio", "GENERAL"),
    ("toscanacentro:Ospedale S. Giuseppe Empoli", "Ospedale San Giuseppe", "Empoli", "", "GENERAL"),
    ("fatebenefratelli:napoli", "Ospedale Buon Consiglio Fatebenefratelli", "Napoli", "fatebenefratelli", "GENERAL"),
    ("fatebenefratelli:benevento", "Ospedale Sacro Cuore di Ges\u00f9 Fatebenefratelli", "Benevento", "fatebenefratelli|sacro cuore", "GENERAL"),
    ("palermotrapani:civico", "Ospedale Civico", "Palermo", "civico", "GENERAL"),
    ("palermotrapani:civico_ped", "Ospedale dei Bambini Di Cristina", "Palermo", "cristina|bambini", "PEDIATRIC"),
    ("palermotrapani:policlinico", "Policlinico Paolo Giaccone", "Palermo", "giaccone|policlinico", "GENERAL"),
    ("palermotrapani:buccheri", "Ospedale Buccheri La Ferla Fatebenefratelli", "Palermo", "buccheri", "GENERAL"),
    ("palermotrapani:villa_sofia", "Ospedale Villa Sofia", "Palermo", "villa sofia", "GENERAL"),
    ("palermotrapani:cervello", "Ospedale Vincenzo Cervello", "Palermo", "cervello", "GENERAL"),
    ("palermotrapani:cervello_ped", "Ospedale Cervello, pronto soccorso pediatrico", "Palermo", "cervello", "PEDIATRIC"),
    ("palermotrapani:ingrassia", "Ospedale Ingrassia", "Palermo", "ingrassia", "GENERAL"),
    ("palermotrapani:partinico", "Ospedale Civico di Partinico", "Partinico", "", "GENERAL"),
    ("palermotrapani:corleone", "Ospedale dei Bianchi", "Corleone", "", "GENERAL"),
    ("palermotrapani:petralia", "Ospedale Madonna Santissima dell'Alto", "Petralia Sottana", "", "GENERAL"),
    ("palermotrapani:giglio", "Fondazione Istituto Giuseppe Giglio", "Cefal\u00f9", "", "GENERAL"),
    ("palermotrapani:termini", "Ospedale Salvatore Cimino", "Termini Imerese", "", "GENERAL"),
    ("palermotrapani:trapani", "Ospedale Sant'Antonio Abate", "Erice", "antonio", "GENERAL"),
    ("palermotrapani:marsala", "Ospedale Paolo Borsellino", "Marsala", "borsellino", "GENERAL"),
    ("palermotrapani:mazara", "Ospedale Abele Ajello", "Mazara del Vallo", "", "GENERAL"),
    ("palermotrapani:castelvetrano", "Ospedale Vittorio Emanuele II", "Castelvetrano", "", "GENERAL"),
    ("palermotrapani:alcamo", "Ospedale San Vito e Santo Spirito", "Alcamo", "", "GENERAL"),
    ("palermotrapani:pantelleria", "Ospedale Bernardo Nagar", "Pantelleria", "", "GENERAL"),
]
# Those of prontosoccorsi.it and others, with the OpenStreetMap object each one is: key, name, kinds, object
KNOWN = [
    ("friuli:114", "Istituto Burlo Garofolo", "PEDIATRIC", "n9767109865"),
    ("friuli:115", "Ospedale di Cattinara", "GENERAL", "w732678830"),
    ("friuli:116", "Ospedale San Giovanni di Dio", "GENERAL", "w133278661"),
    ("friuli:117", "Ospedale di Latisana", "GENERAL", "n5016251727"),
    ("friuli:118", "Ospedale Maggiore", "GENERAL", "w629275393"),
    ("friuli:119", "Ospedale San Polo", "GENERAL", "n2929114188"),
    ("friuli:120", "Ospedale di Palmanova", "GENERAL", "w907493048"),
    ("friuli:121", "Ospedale Santa Maria degli Angeli, pronto soccorso pediatrico", "PEDIATRIC", "n5016319930"),
    ("friuli:122", "Ospedale Santa Maria della Misericordia, pronto soccorso pediatrico", "PEDIATRIC", "w110525946"),
    ("friuli:123", "Ospedale Santa Maria degli Angeli", "GENERAL", "n5016315991"),
    ("friuli:124", "Ospedale di San Daniele", "GENERAL", "n5016295390"),
    ("friuli:125", "Ospedale Santa Maria dei Battuti", "GENERAL", "w192212386"),
    ("friuli:126", "Ospedale San Giovanni dei Battuti", "GENERAL", "w374962267"),
    ("friuli:127", "Ospedale Sant'Antonio Abate", "GENERAL", "w837936481"),
    ("friuli:128", "Ospedale Santa Maria della Misericordia", "GENERAL", "n4558831428"),
    ("cosenza:138", "Ospedale Beato Angelo", "GENERAL", "w265588643"),
    ("cosenza:139", "Ospedale di Cariati", "GENERAL", "w783629413"),
    ("cosenza:140", "Ospedale Ferrari", "GENERAL", "w783649912"),
    ("cosenza:141", "Ospedale Giovanni Iannelli", "GENERAL", "n12006361239"),
    ("cosenza:142", "Ospedale Guido Compagna", "GENERAL", "w824232032"),
    ("cosenza:143", "Ospedale San Francesco di Paola", "GENERAL", "w301389106"),
    ("cosenza:145", "Ospedale Nicola Giannettasio", "GENERAL", "w295138561"),
    ("cosenza:146", "Ospedale di San Giovanni in Fiore", "GENERAL", "w175797545"),
    ("cosenza:147", "Ospedale di Trebisacce", "GENERAL", "w278018645"),
    ("caserta:343", "Ospedale Sant'Anna e San Sebastiano", "GENERAL", "n5254646845"),
    ("vercelli:346", "Ospedale Santi Pietro e Paolo", "GENERAL", "r14568054"),
    ("vercelli:347", "Ospedale Sant'Andrea", "GENERAL", "w85774753"),
    ("siena:scotte", "Policlinico Santa Maria alle Scotte", "GENERAL", "w47120406"),
    ("teramo:TERAMO", "Ospedale Giuseppe Mazzini", "GENERAL", "w120171255"),
    ("teramo:GIULIANOVA", "Ospedale Maria Santissima dello Splendore", "GENERAL", "r19581797"),
    ("teramo:ATRI", "Ospedale San Liberatore", "GENERAL", "w224748948"),
    ("teramo:SANT'OMERO", "Ospedale Val Vibrata", "GENERAL", "w125433560"),
]
# Cariati's hospital is a building without a name, which fetch.py doesn't get
UNNAMED = {"w783629413": {"pos": (39.489737, 16.958348), "address": "", "phone": ""}}
# Where a service gives the wrong place: the object it is
MISPLACED = {"lombardia:33697437": "n6089499834"}
# InfoPS's names all begin with "Pronto Soccorso", and some are garbled
BOLOGNA = {
    1: "Policlinico Sant'Orsola", 2: "Ospedale Maggiore", 3: "Ospedale Maggiore, pronto soccorso pediatrico", 7: "Ospedale Maggiore, pronto soccorso ostetrico",
    8: "Ospedale di San Giovanni in Persiceto", 12: "Ospedale Maggiore, pronto soccorso ortopedico", 19: "Policlinico Sant'Orsola, pronto soccorso oculistico",
    20: "Policlinico Sant'Orsola, pronto soccorso pediatrico", 24: "Policlinico Sant'Orsola, pronto soccorso ostetrico-ginecologico", 26: "Istituto Ortopedico Rizzoli",
}
# Latina's I.C.O.T., which has no coordinates either
LAZIO_KINDS = {"21200": ["TRAUMA"]}
LAZIO_MATCH = {"21200": "icot", "00200": "scala", "91500": "campus", "90402": "palidoro|bambino", "30800": "casilino", "92400": "tor vergata"}
# Emergency rooms that a complete service leaves out all the same
MISSED = r"eastman"
# Villages without a hospital, where out-of-hours doctors are mapped as an emergency room
NO_HOSPITAL = {"Arielli", "Forenza", "Fossa", "Francavilla al Mare", "Gagliano Aterno", "Lucoli"}


# Names that say nothing of which one it is
GENERIC = r"(?i)((d\.?e\.?a\.?|ingresso) )?pronto soccorso( ospedale)?|ospedale( civile)?"


class Municipalities:
    def __init__(self, path):
        self.items = []
        for f in json.load(open(path, encoding="utf-8"))["features"]:
            g = f["geometry"]
            polygons = g["coordinates"] if g["type"] == "MultiPolygon" else [g["coordinates"]]
            for rings in polygons:
                xs, ys = [p[0] for p in rings[0]], [p[1] for p in rings[0]]
                self.items.append((min(xs), max(xs), min(ys), max(ys), rings, f["properties"]))

    @staticmethod
    def inside(ring, x, y):
        result, j = False, len(ring) - 1
        for i in range(len(ring)):
            (xi, yi), (xj, yj) = ring[i][:2], ring[j][:2]
            if (yi > y) != (yj > y) and x < (xj - xi) * (y - yi) / (yj - yi) + xi:
                result = not result
            j = i
        return result

    def at(self, pos):
        y, x = pos
        for x0, x1, y0, y1, rings, props in self.items:
            if x0 <= x <= x1 and y0 <= y <= y1 and self.inside(rings[0], x, y) and not any(self.inside(r, x, y) for r in rings[1:]):
                return props
        return None


def tidy(name):
    return re.sub(r"\s+", " ", html.unescape(name)).strip(" -")


def live_rooms(folder):
    """key, name, kinds, position (or None), address, city, phone."""

    def load(name):
        return json.load(open(os.path.join(folder, name), encoding="utf-8"))

    for r in load("lombardia.json")["output"]:
        yield {"key": "lombardia:" + r["id"], "name": tidy(re.sub(r"\s+PS Generale$", "", r["nome"])), "kinds": osm.kinds(r["nome"]),
               "pos": (float(r["lat"]), float(r["lon"])), "address": tidy(r["indirizzo"] or "")}
    for page in load("veneto.json"):
        positions = json.loads(re.search(r"parseJSON\('(.*?)'\)", page).group(1).replace("\\'", "'"))
        for row, p in zip(re.split(r'<tr class="(?:pari|dispari)">', page)[1:], positions):
            name = tidy(re.search(r'psNomePs">([^<]*)', row).group(1))
            address = tidy(re.search(r'psIndirizzo">([^<]*)', row).group(1))
            yield {"key": "veneto:" + name, "name": name, "kinds": osm.kinds(name), "pos": (p["lat"], p["lng"]), "address": re.split(r",\s*(?=[^,]*, \d{5})", address)[0].strip(" ,")}
    for r in load("liguria.json"):
        name = tidy(r["descOsp"]) if r["descOsp"].startswith("Ospedale") else "Ospedale " + tidy(r["breveOsp"])
        yield {"key": "liguria:" + r["codOsp"], "name": name, "kinds": osm.kinds(name + " " + (r["classificazione"] or "")),
               "pos": (r["latitudine"], r["longitudine"]), "address": tidy(" ".join(filter(None, (r["indirizzo"], r["civico"]))))}
    for r in load("trentino.json"):
        r = r["risposta"]["pronto_soccorso"]["reparto"]
        yield {"key": "trentino:" + r["codice"], "name": tidy(r["ospedale"]).replace("soccorso", "Soccorso").replace("generale", "Generale"), "kinds": osm.kinds(r["ospedale"]), "city": TRENTINO[r["codice"][:3]]}
    for code, city in ALTO_ADIGE.items():
        yield {"key": "altoadige:" + code, "name": "", "kinds": ["GENERAL"], "city": city}
    for name, city in TOSCANA_SUD_EST.items():
        yield {"key": "toscanasudest:" + name, "name": "", "kinds": ["GENERAL"], "city": city}
    for key, name, city, match, kinds in OTHERS:
        yield {"key": key, "name": name, "kinds": kinds.split(","), "city": city, "match": match}
    for key, name, kinds, element in KNOWN:
        yield {"key": key, "name": name, "kinds": kinds.split(","), "element": element}
    for r in load("bologna.json")["results"]:
        place = r["location"]
        yield {"key": "bologna:" + str(r["id"]), "name": BOLOGNA.get(r["id"]) or tidy(r["name"].replace("Pronto Soccorso", "")), "kinds": osm.kinds(r["name"]),
               "pos": tuple(float(x) for x in place["coordinates"].split(",")), "address": tidy(place["address"].split(" - ")[0])}
    for r in load("lazio.json"):
        name = tidy(r["ISTITUTO"]).replace("Pol. Univ.", "Policlinico Universitario").replace("FBF", "Fatebenefratelli")
        name = re.sub("(Citta|Trinita|Gesu)'", lambda m: {"Citta": "Citt\u00e0", "Trinita": "Trinit\u00e0", "Gesu": "Ges\u00f9"}[m.group(1)], name)
        if name == "Ospedale Civile":
            name += " di " + r["COMUNE"]
        elif not re.search(r"ospedal|policlinico|hospital|campus|\.t\.o|\.o\.t|bambino", name, re.I):
            name = "Ospedale " + name
        room = {"key": "lazio:" + r["CODICE"], "name": name, "kinds": LAZIO_KINDS.get(r["CODICE"]) or osm.kinds(name.replace(".", "")), "city": r["COMUNE"], "match": LAZIO_MATCH.get(r["CODICE"])}
        if r["lat"]:
            street = " ".join(r[c] or "" for c in ("tipostrada", "nomestrada", "civico")).replace("SNC", "").split()
            street = [w if re.fullmatch("[IVX]{2,}", w) else w.lower() if i and re.fullmatch("(?i)d(i|ei|el|ella|elle|ell'|egli)|in", w) else w.capitalize() if w == w.upper() and len(w) > 1 else w for i, w in enumerate(street)]
            # Some of its positions are a kilometre off, so OpenStreetMap's go first
            word = max(re.findall(r"\w+", r["ISTITUTO"]), key=len)
            room.update(pos=(float(r["lat"]), float(r["lon"])), address=" ".join(street), near=LAZIO_MATCH.get(r["CODICE"], word))
        yield room


def main(folder, out):
    places = Municipalities(os.path.join(folder, "municipalities.geojson"))
    rooms = osm.emergency_rooms(os.path.join(folder, "osm.json"))
    hospitals = [osm.element(e) for e in json.load(open(os.path.join(folder, "osm.json"), encoding="utf-8"))["elements"]]
    for r in rooms + hospitals:
        r["place"] = places.at(r["pos"])
    rooms = [r for r in rooms if r["place"]]

    live = []
    for r in live_rooms(folder):
        r["from_osm"] = ""
        element = r.get("element") or MISPLACED.get(r["key"])
        if element:
            found = next((h for h in rooms + hospitals if h["key"] == "osm:" + element), None) or UNNAMED.get(element)
            if not found:
                print("NOT IN OSM", r["key"], element)
                continue
            r["pos"], r["from_osm"] = found["pos"], "osm:" + element
            r["address"], r["phone"] = r.get("address") or found["address"], found["phone"]
        if not r.get("pos"):
            fits = lambda h: h["place"] and h["place"]["name"].split("/")[0] == r["city"] and (not r.get("match") or re.search(r["match"], h["name"], re.I))
            found = [h for h in rooms if fits(h)] or [h for h in hospitals if fits(h) and h["name"]]
            if not found:
                print("NOT PLACED", r["key"], r["city"])
                continue
            # A town with several: the one with the most said about it is the main hospital
            best = max(found, key=lambda h: len(h["tags"]))
            if len(found) > 1:
                print("placed", r["key"], "at", best["name"], "among", [h["name"] for h in found])
            r["pos"], r["name"], r["from_osm"] = best["pos"], r["name"] or best["name"] or "Ospedale di " + r["city"], best["key"]
            r["address"], r["phone"] = best["address"], best["phone"]
        if r.get("near"):
            named = sorted((osm.distance(h["pos"], r["pos"]), h not in rooms, h["key"]) for h in rooms + hospitals if re.search(r["near"], h["name"], re.I) and osm.distance(h["pos"], r["pos"]) < 2500)
            if named:
                far, _, key = min(named, key=lambda n: (n[1], n[0]))
                if far > 300:
                    print("moved by %d m:" % far, r["key"], r["name"])
                    r["pos"], r["from_osm"] = next(h["pos"] for h in rooms + hospitals if h["key"] == key), key
            else:
                print("not in OSM:", r["key"], r["name"])
        r["place"] = places.at(r["pos"])
        if not r["place"]:
            print("OUTSIDE ITALY", r)
        live.append(r)

    grid = osm.Grid([h for h in hospitals if "hospital" in (h["tags"].get("amenity"), h["tags"].get("healthcare"))], lambda h: h["pos"])
    kept = []
    for r in rooms:
        place = r["place"]
        if place["name"] in NO_HOSPITAL:
            continue
        same = [l for l in live if osm.distance(l["pos"], r["pos"]) < 500]
        if same:
            continue
        if re.search(MISSED, r["name"], re.I):
            pass
        elif place["reg_istat_code"] in COMPLETE_REGIONS or place["prov_istat_code"] in COMPLETE_PROVINCES:
            print("only in OSM, left out:", r["name"] or "?", "|", place["name"], place["prov_acr"])
            continue
        # A large campus, mapped more than once
        if r["name"] and any(k["name"] == r["name"] and osm.distance(k["pos"], r["pos"]) < 3000 for k in kept):
            continue
        r["name"] = re.sub(r"(?i)^(ingresso )?pronto soccorso (?=ospedal|policlinico|istituto|irccs)|\s*-\s*(emergency|accesso ambulanze)$", "", r["name"])
        if not r["name"] or re.fullmatch(GENERIC, r["name"]):
            named = [h for d, h in grid.near(r["pos"], 700) if h["name"] and not re.fullmatch(GENERIC, h["name"]) and not osm.NOT_ER.search(h["name"])]
            if named and r["kinds"] == ["GENERAL"]:
                r["name"] = named[0]["name"]
        if not r["name"] and not r.get("entrances"):
            continue
        if not r["name"] or re.fullmatch(GENERIC, r["name"]):
            r["name"] = (r["name"] or "Ospedale") + " di " + place["name"].split("/")[0]
        kept.append(r)

    def write(name, items, extra):
        with open(os.path.join(out, name), "w", encoding="utf-8") as f:
            for r in sorted(items, key=lambda r: r["key"]):
                p = r["place"]
                row = [r["key"], tidy(r["name"]), ",".join(r["kinds"]), "%.5f" % r["pos"][0], "%.5f" % r["pos"][1], r.get("address", ""),
                       p["name"].split("/")[0], p["prov_acr"], r.get("phone", "")] + ([r["from_osm"]] if extra else [])
                f.write("\t".join(re.sub(r"\s+", " ", c) for c in row) + "\n")
        print(name, len(items))

    write("catalogue_osm.tsv", kept, False)
    write("catalogue_live.tsv", live, True)


if __name__ == "__main__":
    main(*sys.argv[1:3])
