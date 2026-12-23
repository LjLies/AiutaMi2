#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 LjL
# SPDX-License-Identifier: GPL-3.0-or-later
"""Emergency rooms in OpenStreetMap: hospitals said to have one, or with an ER entrance nearby."""

import json
import math
import re

QUERY = (
    '[out:json][timeout:170];area["ISO3166-1"="IT"][admin_level=2]->.it;('
    'nwr["amenity"="hospital"](area.it);nwr["healthcare"="hospital"](area.it);'
    'nwr["emergency"="emergency_ward_entrance"](area.it););out center tags;'
)

HAS_ER = {"yes", "designated", "emergency_ward", "emergency_ward_entrance"}
# An entrance belongs to the nearest hospital within this distance (campuses are large)
ENTRANCE_M = 500
# Two hospitals closer than this are the same one mapped twice, or two buildings of it
SAME_M = 350

# Mapped as hospitals with an ER, but aren't: out-of-hours doctors, ambulance stations, clinics...
NOT_ER = re.compile(
    r"guardia medica|continuit[aà] assistenziale|suem|\b118\b|arciconfraternita|^misericordia( di .*)?$|croce (rossa|verde|bianca|blu|gialla|azzurra)"
    r"|pubblica assistenza|veterinari|ambulator|poliambulator|casa (della|di) comunit|residenza|\brsa\b|\bcau\b|farmacia|dialisi"
    r"|elisoccorso|eliporto|day hospital|riabilitazione|hospice|psichiatri|salute mentale|\bnpia\b|chirurgia (plastica|toracica)"
    r"|(casa|citt[aà]|cittadella) della (salute|sanit)|distretto|\bdsb\b|polisanitario|centro (servizi|socio)|struttura sanitaria"
    r"|confraternita|cinofilo|soccorso degli alpini|sigonella|\binam\b|casa di fausta|villa (delle magnolie|verde)|^asl\b(?!.*ospedale)"
    r"|primo soccorso|aeroport|estivo|ospedale di comunit",
    re.I,
)

KINDS = [
    ("PEDIATRIC", r"pediatr|bambin[oi]|infantile|meyer|gaslini|santobono"),
    ("OBSTETRIC", r"ostetri|ginecolog|maternit|materno|sant'anna di torino"),
    ("EYE", r"oculist|oftalm|ophthalm"),
    ("TRAUMA", r"traumatolog|ortoped|\bcto\b"),
    ("CARDIAC", r"cardiolog"),
    ("DENTAL", r"odontoiatr|eastman"),
    ("FIRST_AID", r"primo intervento|\bppi\b"),
]


def kinds(name):
    """What a facility treats, from its name; general if nothing says otherwise."""
    found = [k for k, pattern in KINDS if re.search(pattern, name, re.I)]
    return found or ["GENERAL"]


def distance(a, b):
    p1, p2 = math.radians(a[0]), math.radians(b[0])
    h = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(b[1] - a[1]) / 2) ** 2
    return 2 * 6371000 * math.asin(math.sqrt(h))


class Grid:
    """Items by rough position, to find those near a point."""

    def __init__(self, items, pos):
        self.cells, self.pos = {}, pos
        for i in items:
            la, lo = pos(i)
            self.cells.setdefault((int(la * 50), int(lo * 50)), []).append(i)

    def near(self, p, metres):
        la, lo = int(p[0] * 50), int(p[1] * 50)
        out = [
            (distance(p, self.pos(i)), i)
            for a in range(la - 1, la + 2) for b in range(lo - 1, lo + 2) for i in self.cells.get((a, b), [])
        ]
        return sorted((x for x in out if x[0] <= metres), key=lambda x: x[0])


def website(tags):
    url = (tags.get("website") or tags.get("contact:website") or tags.get("url") or "").split(";")[0].strip()
    return url if not url or "://" in url else "https://" + url


def element(e):
    c = e.get("center", e)
    t = e["tags"]
    street = " ".join(x for x in (t.get("addr:street"), t.get("addr:housenumber")) if x)
    return {
        "key": "osm:" + e["type"][0] + str(e["id"]), "name": (t.get("name:it") or t.get("name") or "").strip(),
        "pos": (c["lat"], c["lon"]), "address": street, "city": t.get("addr:city", ""), "tags": t,
        "phone": (t.get("phone") or t.get("contact:phone") or "").split(";")[0].strip(),
        "website": website(t),
    }


def emergency_rooms(path):
    items = [element(e) for e in json.load(open(path, encoding="utf-8"))["elements"]]
    entrances = [i for i in items if i["tags"].get("emergency") == "emergency_ward_entrance" and i["tags"].get("amenity") != "hospital"
                 and i["tags"].get("emergency_ward_entrance") != "rescue_service"]
    hospitals = [i for i in items if "hospital" in (i["tags"].get("amenity"), i["tags"].get("healthcare")) and not NOT_ER.search(i["name"])]
    grid = Grid(hospitals, lambda i: i["pos"])
    for e in entrances:
        near = [h for _, h in grid.near(e["pos"], ENTRANCE_M) if h["tags"].get("emergency") != "no"]
        # A hospital with a name over one of its buildings
        named = [h for h in near if h["name"]]
        if near:
            (named or near)[0].setdefault("entrances", []).append(e)
        elif not NOT_ER.search(e["name"]):
            hospitals.append(e)
            e["entrances"] = [e]
    rooms = [h for h in hospitals if h.get("entrances") or h["tags"].get("emergency") in HAS_ER]
    for r in rooms:
        r["kinds"] = kinds(r["name"])
        if r.get("entrances"):
            best = min(r["entrances"], key=lambda e: (e["tags"].get("emergency_ward_entrance") not in ("walk-in", "all"), distance(e["pos"], r["pos"])))
            r["pos"] = best["pos"]
    # The best described of those in the same place
    rooms.sort(key=lambda r: (not r["name"], re.fullmatch(r"(?i)pronto soccorso|ospedale", r["name"]) is not None,
                              not r.get("entrances"), -len(r["tags"])))
    kept = []
    for r in rooms:
        if not any(distance(k["pos"], r["pos"]) < SAME_M and (k["kinds"] == r["kinds"] or not r["name"]) for k in kept):
            kept.append(r)
    return kept
