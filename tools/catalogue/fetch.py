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
# "Dati di struttura e di attività dei reparti presenti in ciascuna struttura di ricovero pubblica ed equiparata" (IODL 2.0)
HOSPITALS = (
    "https://www.dati.salute.gov.it/sites/default/files/2024-05/"
    "Dati_di_anagrafe_e_di_attivit%C3%A0_delle_Strutture_di_Ricovero_Pubbliche_ed_equiparate.csv"
)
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
    headers = {"Authorization": "Bearer " + token["access_token"], "Content-Type": "application/json"}
    body = json.dumps({"sigla": "", "lat": "0", "lon": "0", "distance": "false"}).encode()
    rooms = json.loads(get(base + "/c/servizi.rl/siss/euol/v2.0.0/v2/lista-pronto-soccorso", body, headers))

    # Only the details have the phone number, which the app would otherwise lack when the service is out of reach
    def phone(room):
        detail = json.loads(get(base + "/c/servizi.rl/siss/euol/v3.0.0/v3/dettaglio-pronto-soccorso", json.dumps({"id": room["id"]}).encode(), headers))
        room["telefono"] = (detail["output"] or {}).get("telefono")

    with concurrent.futures.ThreadPoolExecutor(4) as pool:
        list(pool.map(phone, rooms["output"]))
    return json.dumps(rooms).encode()


def veneto():
    def province(p):
        form = urllib.parse.urlencode({"ulss": "", "provincia": p, "nomePs": "", "cerca": ""}).encode()
        pages = [get(VENETO, form).decode()]
        total = int(re.search(r"(\d+) element[oi] trovat", pages[0]).group(1))
        pages += [get(VENETO + f"&page={n}", form).decode() for n in range(2, (total + 4) // 5 + 1)]
        return pages

    with concurrent.futures.ThreadPoolExecutor(4) as pool:
        return json.dumps([page for pages in pool.map(province, ["BL", "PD", "RO", "TV", "VE", "VR", "VI"]) for page in pages]).encode()


LAZIO_REPORT = "7912cef6-a620-4e18-af0d-771dcb9d5a42"
LAZIO_COLUMNS = ["CODICE", "ISTITUTO", "TIPO", "COMUNE", "lat", "lon", "tipostrada", "nomestrada", "civico"]


def lazio():
    """The table behind the region's public Power BI report, one list per row."""
    select = [{"Column": {"Expression": {"SourceRef": {"Source": "p"}}, "Property": c}, "Name": c} for c in LAZIO_COLUMNS]
    command = {
        "Query": {"Version": 2, "From": [{"Name": "p", "Entity": "prontoSoccorsoAffollamento", "Type": 0}], "Select": select},
        "Binding": {"Version": 1, "Primary": {"Groupings": [{"Projections": list(range(len(select)))}]},
                    "DataReduction": {"DataVolume": 3, "Primary": {"Window": {"Count": 500}}}},
    }
    query = {"version": "1.0.0", "modelId": 2250073, "queries": [{"Query": {"Commands": [{"SemanticQueryDataShapeCommand": command}]}}]}
    answer = json.loads(get("https://wabi-west-europe-f-primary-api.analysis.windows.net/public/reports/querydata?synchronous=true",
                            json.dumps(query).encode(), {"Content-Type": "application/json", "X-PowerBI-ResourceKey": LAZIO_REPORT}))
    data = answer["results"][0]["result"]["data"]["dsr"]["DS"][0]
    rows, before, schema = [], None, None
    for row in data["PH"][0]["DM0"]:
        schema = schema or row["S"]
        values, now = iter(row.get("C", [])), []
        for i, column in enumerate(schema):
            # Left out if the same as in the row before (R), or null; texts are often numbers in a dictionary
            if row.get("R", 0) >> i & 1:
                now.append(before[i])
            elif row.get("\u00d8", 0) >> i & 1:
                now.append(None)
            else:
                v = next(values)
                now.append(data["ValueDicts"][column["DN"]][v] if "DN" in column and isinstance(v, int) else v)
        before = now
        rows.append(now)
    return json.dumps([dict(zip(LAZIO_COLUMNS, r)) for r in rows], ensure_ascii=False).encode()


JOBS = {
    "osm.json": lambda: get(OVERPASS, urllib.parse.urlencode({"data": osm.QUERY}).encode()),
    "municipalities.geojson": lambda: get(MUNICIPALITIES),
    "hospitals.csv": lambda: get(HOSPITALS),
    "lombardia.json": lombardy,
    "veneto.json": veneto,
    "liguria.json": lambda: get("https://pslive.regione.liguria.it/api/prontosoccorso/all"),
    "trentino.json": lambda: get("https://servizi.apss.tn.it/opendata/STATOPS001.json"),
    "bologna.json": lambda: get("https://infops.aosp.bo.it/er/v1/facilities"),
    "lazio.json": lazio,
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
