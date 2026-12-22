#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 LjL
# SPDX-License-Identifier: GPL-3.0-or-later
"""Downloads what build.py needs into a directory: OpenStreetMap, the municipalities, and the
lists of emergency rooms of the live services. LOMBARDY_CLIENT is needed for Lombardy's."""

import concurrent.futures
import json
import os
import re
import sys
import urllib.parse
import urllib.request

import osm

OVERPASS = "https://overpass.private.coffee/api/interpreter"
MUNICIPALITIES = "https://raw.githubusercontent.com/openpolis/geojson-italy/master/geojson/limits_IT_municipalities.geojson"
VENETO = (
    "https://salute.regione.veneto.it/servizi/situazione-nei-pronto-soccorso?p_p_id=PRONTOSOCCORSO_WAR_portalprontosoccorso_INSTANCE_o0QZ"
    "&p_p_lifecycle=1&p_p_state=normal&p_p_mode=view&p_p_col_id=column-1&p_p_col_count=1"
)


def get(url, data=None, headers=None):
    request = urllib.request.Request(url, data, {"User-Agent": "Mozilla/5.0 (catalogue build)", **(headers or {})})
    with urllib.request.urlopen(request, timeout=200) as r:
        return r.read()


def lombardy():
    client = os.environ["LOMBARDY_CLIENT"]
    base = "https://api.servizirl.it"
    token = json.loads(get(base + "/oauth2/token?grant_type=client_credentials&scope=ref_euol%20gp_app", b"", {"Authorization": "Basic " + client}))
    body = json.dumps({"sigla": "", "lat": "0", "lon": "0", "distance": "false"}).encode()
    return get(base + "/c/servizi.rl/siss/euol/v2.0.0/v2/lista-pronto-soccorso", body,
               {"Authorization": "Bearer " + token["access_token"], "Content-Type": "application/json"})


def veneto():
    def province(p):
        form = urllib.parse.urlencode({"ulss": "", "provincia": p, "nomePs": "", "cerca": ""}).encode()
        pages = [get(VENETO, form).decode()]
        total = int(re.search(r"(\d+) element[oi] trovat", pages[0]).group(1))
        pages += [get(VENETO + f"&page={n}", form).decode() for n in range(2, (total + 4) // 5 + 1)]
        return pages

    with concurrent.futures.ThreadPoolExecutor(4) as pool:
        return json.dumps([page for pages in pool.map(province, ["BL", "PD", "RO", "TV", "VE", "VR", "VI"]) for page in pages]).encode()


JOBS = {
    "osm.json": lambda: get(OVERPASS, urllib.parse.urlencode({"data": osm.QUERY}).encode()),
    "municipalities.geojson": lambda: get(MUNICIPALITIES),
    "lombardia.json": lombardy,
    "veneto.json": veneto,
    "liguria.json": lambda: get("https://pslive.regione.liguria.it/api/prontosoccorso/all"),
    "trentino.json": lambda: get("https://servizi.apss.tn.it/opendata/STATOPS001.json"),
    "altoadige.json": lambda: get("https://dati.retecivica.bz.it/services/PS_Queue/json"),
}

if __name__ == "__main__":
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    wanted = sys.argv[2:] or list(JOBS)
    with concurrent.futures.ThreadPoolExecutor() as pool:
        for name, data in zip(wanted, pool.map(lambda n: JOBS[n](), wanted)):
            with open(os.path.join(out, name), "wb") as f:
                f.write(data)
            print(name, len(data))
