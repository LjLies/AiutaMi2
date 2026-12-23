#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 LjL
# SPDX-License-Identifier: GPL-3.0-or-later
"""Builds the offline catalogue from what fetch.py downloaded.

    python3 fetch.py DIR && python3 build.py DIR ../../app/src/main/assets

Writes catalogue_osm.tsv (from OpenStreetMap, ODbL) and catalogue_live.tsv (the emergency rooms
that the live services list). Columns: key, name, kinds, lat, lon, address, municipality, province,
phone, website. A live service's emergency room is left out of the OpenStreetMap file. Where a service
gives no coordinates, they are OpenStreetMap's, and catalogue_live.tsv says so in a last column.

Phone numbers come from contacts.tsv first, which says where each was found, then from the live
service, then from OpenStreetMap. Addresses still missing come from the Ministry of Health.
"""

import csv
import html
import json
import os
import re
import sys
import unicodedata

import osm

# The live services that list every emergency room of their area: what only OpenStreetMap has there
# is a closed one, a clinic, or a duplicate, but for those in MISSED. Region or province codes, by ISTAT. (Veneto's service
# lacks some that are open, such as Legnago's and Este's.)
COMPLETE_REGIONS = {"02", "03", "06", "07", "12", "13", "16", "20"}
COMPLETE_PROVINCES = {"021", "022"}

# Services that give no coordinates: the municipality of each of their emergency rooms
TRENTINO = {"001": "Trento", "004": "Borgo Valsugana", "005": "Cles", "006": "Rovereto", "007": "Tione di Trento", "010": "Arco", "014": "Cavalese"}
ALTO_ADIGE = {"041001": "Bolzano", "041002": "Merano", "041004": "Bressanone", "041005": "Brunico", "041006": "Vipiteno", "041007": "San Candido", "041011": "Silandro"}
TOSCANA_SUD_EST = {
    "Casentino Bibbiena": "Bibbiena", "La Fratta Cortona": "Cortona", "La Gruccia Montevarchi": "Montevarchi", "San Donato Arezzo": "Arezzo",
    "Castel del Piano": "Castel del Piano", "F. Petruccioli Pitigliano": "Pitigliano", "Misericordia Grosseto": "Grosseto",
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
    ("friuli:63576", "Istituto Burlo Garofolo", "PEDIATRIC", "n9767109865"),
    ("friuli:61857", "Ospedale di Cattinara", "GENERAL", "w732678830"),
    ("friuli:54932", "Ospedale San Giovanni di Dio", "GENERAL", "w133278661"),
    ("friuli:38341", "Ospedale di Latisana", "GENERAL", "n5016251727"),
    ("friuli:61860", "Ospedale Maggiore", "GENERAL", "w629275393"),
    ("friuli:54960", "Ospedale San Polo", "GENERAL", "n2929114188"),
    ("friuli:38825", "Ospedale di Palmanova", "GENERAL", "w907493048"),
    ("friuli:46978", "Ospedale Santa Maria degli Angeli, pronto soccorso pediatrico", "PEDIATRIC", "n5016319930"),
    ("friuli:52857", "Ospedale Santa Maria della Misericordia, pronto soccorso pediatrico", "PEDIATRIC", "w110525946"),
    ("friuli:32487", "Ospedale Santa Maria degli Angeli", "GENERAL", "n5016315991"),
    ("friuli:51221", "Ospedale di San Daniele", "GENERAL", "n5016295390"),
    ("friuli:68693", "Ospedale Santa Maria dei Battuti", "GENERAL", "w192212386"),
    ("friuli:68692", "Ospedale San Giovanni dei Battuti", "GENERAL", "w374962267"),
    ("friuli:37219", "Ospedale Sant'Antonio Abate", "GENERAL", "w837936481"),
    ("friuli:52858", "Ospedale Santa Maria della Misericordia", "GENERAL", "n4558831428"),
    ("friuli:37372", "Punto di primo intervento di Lignano", "FIRST_AID", "w431099756"),
    ("friuli:70960", "Punto di primo intervento di Grado", "FIRST_AID", "n9969764818"),
    ("cosenza:138", "Ospedale Beato Angelo", "GENERAL", "w265588643"),
    ("cosenza:139", "Ospedale di Cariati", "GENERAL", "w783629413"),
    ("cosenza:140", "Ospedale Ferrari", "GENERAL", "w783649912"),
    ("cosenza:141", "Ospedale Giovanni Iannelli", "GENERAL", "n12006361239"),
    ("cosenza:142", "Ospedale Guido Compagna", "GENERAL", "w824232032"),
    ("cosenza:143", "Ospedale San Francesco di Paola", "GENERAL", "w301389106"),
    ("cosenza:145", "Ospedale Nicola Giannettasio", "GENERAL", "w295138561"),
    ("cosenza:146", "Ospedale di San Giovanni in Fiore", "GENERAL", "w175797545"),
    ("cosenza:147", "Ospedale di Trebisacce", "GENERAL", "w278018645"),
    ("caserta:ospedale", "Ospedale Sant'Anna e San Sebastiano", "GENERAL", "n5254646845"),
    ("vercelli:346", "Ospedale Santi Pietro e Paolo", "GENERAL", "r14568054"),
    ("vercelli:347", "Ospedale Sant'Andrea", "GENERAL", "w85774753"),
    ("laquila:130001-PS", "Ospedale San Salvatore", "GENERAL", "n7252314377"),
    ("laquila:130001-PED", "Ospedale San Salvatore, pronto soccorso pediatrico", "PEDIATRIC", "r9113819"),
    ("laquila:130002-PS", "Ospedale Santissima Annunziata", "GENERAL", "w380205680"),
    ("laquila:130003-PS", "Ospedale Santi Filippo e Nicola", "GENERAL", "w211715359"),
    ("laquila:130005-PS", "Ospedale di Castel di Sangro", "GENERAL", "w1271393350"),
    ("laquila:130006-PS", "Ospedale Umberto I, punto di primo intervento", "FIRST_AID", "w485662059"),
    ("laquila:130009-PS", "Ospedale Serafino Rinaldi, punto di primo intervento", "FIRST_AID", "w869739545"),
    ("chieti:130026-PS", "Ospedale Santissima Annunziata", "GENERAL", "n12396257716"),
    ("chieti:130028-PS", "Ospedale Renzetti", "GENERAL", "n5938572258"),
    ("chieti:130029-PS", "Ospedale San Pio da Pietrelcina", "GENERAL", "w352623663"),
    ("chieti:130030-PS", "Ospedale San Camillo de Lellis", "GENERAL", "w1510496836"),
    ("chieti:130031-PS", "Ospedale Maria Santissima Immacolata, punto di primo intervento", "FIRST_AID", "n2698604323"),
    ("chieti:130032-PS", "Ospedale Gaetano Bernabeo", "GENERAL", "w895809040"),
    ("pescara:Pescara", "Ospedale Santo Spirito", "GENERAL", "n7960065575"),
    ("pescara:Popoli", "Ospedale Santissima Trinit\u00e0", "GENERAL", "r11543878"),
    ("pescara:Penne", "Ospedale San Massimo", "GENERAL", "n8856823700"),
    ("molise:140001", "Ospedale Cardarelli", "GENERAL", "w403887709"),
    ("molise:140006", "Ospedale Veneziale", "GENERAL", "w161721687"),
    ("molise:140007", "Ospedale San Timoteo", "GENERAL", "w62040391"),
    ("molise:140101", "Ospedale San Francesco Caracciolo", "GENERAL", "w289693299"),
    ("messina:190323", "Ospedale Cutroni Zodda", "GENERAL", "w140380133"),
    ("messina:190324", "Ospedale di Lipari", "GENERAL", "n5279064527"),
    ("messina:190325", "Ospedale Giuseppe Fogliani", "GENERAL", "w137226121"),
    ("messina:190326", "Ospedale San Vincenzo", "GENERAL", "w406953876"),
    ("messina:190327", "Ospedale Santissimo Salvatore", "GENERAL", "n6755538007"),
    ("messina:190328", "Ospedale Barone Romeo", "GENERAL", "w232688435"),
    ("messina:190329", "Ospedale di Sant'Agata Militello", "GENERAL", "w264842846"),
    ("sardegna:14462", "Ospedale Santissima Annunziata", "GENERAL", "n5244815095"),
    ("sardegna:2684", "Clinica ostetrica e ginecologica di Sassari", "OBSTETRIC", "n4469708307"),
    ("sardegna:2683", "Pronto soccorso pediatrico di Sassari", "PEDIATRIC", "n4469708307"),
    ("sardegna:164", "Ospedale Civile di Alghero", "GENERAL", "w665384879"),
    ("sardegna:171", "Ospedale Antonio Segni", "GENERAL", "n5241773442"),
    ("sardegna:29", "Ospedale Giovanni Paolo II", "GENERAL", "n5241778639"),
    ("sardegna:31", "Ospedale Paolo Dettori", "GENERAL", "n5241780481"),
    ("sardegna:30", "Ospedale Paolo Merlo", "GENERAL", "n5241787111"),
    ("sardegna:273", "Ospedale San Francesco", "GENERAL", "w148652958"),
    ("sardegna:275", "Ospedale San Francesco, pronto soccorso pediatrico", "PEDIATRIC", "w148652958"),
    ("sardegna:274", "Ospedale San Camillo", "GENERAL", "w238990784"),
    ("sardegna:134", "Ospedale Nostra Signora della Mercede", "GENERAL", "n5241825934"),
    ("sardegna:222", "Ospedale San Martino", "GENERAL", "n5244721499"),
    ("sardegna:464", "Ospedale San Martino, pronto soccorso ginecologico", "OBSTETRIC", "n5244721499"),
    ("sardegna:226", "Ospedale San Martino, pronto soccorso pediatrico", "PEDIATRIC", "n5244721499"),
    ("sardegna:230", "Ospedale Mastino", "GENERAL", "w1302708644"),
    ("sardegna:65354", "Ospedale Nostra Signora di Bonaria", "GENERAL", "n5244748721"),
    ("sardegna:229", "Ospedale Sirai", "GENERAL", "n5244752939"),
    ("sardegna:278", "Ospedale CTO di Iglesias", "GENERAL", "n5244767321"),
    ("sardegna:495", "Ospedale Santissima Trinit\u00e0", "GENERAL", "n5244771451"),
    ("sardegna:497", "Ospedale San Giuseppe Calasanzio", "GENERAL", "n5244784884"),
    ("sardegna:498", "Ospedale San Marcellino", "GENERAL", "n5244787938"),
    ("sardegna:200", "Ospedale San Michele (Brotzu)", "GENERAL", "n5244797274"),
    ("sardegna:201", "Ospedale San Michele (Brotzu), pronto soccorso pediatrico", "PEDIATRIC", "n5244797274"),
    ("sardegna:6422", "Policlinico Duilio Casula", "GENERAL", "n12815113068"),
    ("sardegna:1492", "Policlinico Duilio Casula, pronto soccorso ginecologico", "OBSTETRIC", "n12815113068"),
    ("puglia:Pronto Soccorso Oculistica - Policlinico di Bari", "Policlinico di Bari, pronto soccorso oculistico", "EYE", "n5808141370"),
    ("puglia:Pronto Soccorso - Altamura", "Ospedale della Murgia Fabio Perinei", "GENERAL", "n5209116084"),
    ("puglia:Pronto Soccorso - Corato", "Ospedale Umberto I", "GENERAL", "w46507668"),
    ("puglia:Pronto Soccorso - S. Paolo - Bari", "Ospedale San Paolo", "GENERAL", "n5207216511"),
    ("puglia:Pronto Soccorso - Di Venere - Bari", "Ospedale Di Venere", "GENERAL", "n5209047477"),
    ("puglia:Pronto Soccorso Centrale - Policlinico di Bari", "Policlinico di Bari", "GENERAL", "n3004263529"),
    ("puglia:Pronto Soccorso - Putignano", "Ospedale Santa Maria degli Angeli", "GENERAL", "n5209102957"),
    ("puglia:Pronto Soccorso Ostetrico - Policlinico di Bari", "Policlinico di Bari, pronto soccorso ostetrico", "OBSTETRIC", "w30276944"),
    ("puglia:Pronto Soccorso - Monopoli Fasano", "Ospedale Monopoli-Fasano", "GENERAL", "w1248295885"),
    ("puglia:Pronto Soccorso - Molfetta", "Ospedale Don Tonino Bello", "GENERAL", "n5209083394"),
    ("puglia:Medicina e Chirurgia d'Accettazione e d'Urgenza pediatrica - Ospedale Pediatrico Giovanni XXIII - Bari", "Ospedale Pediatrico Giovanni XXIII", "PEDIATRIC", "n5209067200"),
    ("puglia:Pronto Soccorso C/o Ospedale \"Vittorio Emanuele II\" - Bisceglie", "Ospedale Vittorio Emanuele II", "GENERAL", "n13108509819"),
    ("puglia:Pronto Soccorso C/o Ospedale \"Mons. A. R. Dimiccoli\" - Barletta", "Ospedale Dimiccoli", "GENERAL", "n5218755171"),
    ("puglia:Pronto Soccorso C/o Ospedale \"L. Bonomo\" - Andria", "Ospedale Lorenzo Bonomo", "GENERAL", "n5218770316"),
    ("puglia:Pronto Soccorso Ospedale \"A. Perrino\"- Brindisi", "Ospedale Antonio Perrino", "GENERAL", "n12696626199"),
    ("puglia:Pronto Soccorso Ospedale - Ostuni", "Ospedale di Ostuni", "GENERAL", "n12739286533"),
    ("puglia:Pronto Soccorso Ospedale \"D. Camberlingo\"- Francavilla Fontana", "Ospedale Dario Camberlingo", "GENERAL", "n5218732653"),
    ("puglia:PRONTO SOCCORSO (DEA 2° LIVELLO)-OSPEDALI RIUNITI-FOGGIA", "Ospedali Riuniti di Foggia", "GENERAL", "n12710711474"),
    ("puglia:Medicina e Chirurgia d’Accettazione e d’Urgenza - San Severo", "Ospedale Teresa Masselli Mascia", "GENERAL", "n5393868658"),
    ("puglia:S.C. Medicina e Chirurgia d'Accettazione e d'Urgenza - Manfredonia", "Ospedale San Camillo de Lellis", "GENERAL", "n5207169978"),
    ("puglia:Pronto Soccorso C/o Ospedale G. Tatarella - Cerignola", "Ospedale Giuseppe Tatarella", "GENERAL", "n5761595422"),
    ("puglia:Pronto Soccorso - P.O. S. Cuore Di Gesù - Gallipoli", "Ospedale Sacro Cuore di Ges\u00f9", "GENERAL", "n1350293449"),
    ("puglia:Pronto Soccorso - P.O. F. Ferrari - Casarano", "Ospedale Francesco Ferrari", "GENERAL", "r6040958"),
    ("puglia:Pronto Soccorso -P.O. S. Caterina Novella - Galatina", "Ospedale Santa Caterina Novella", "GENERAL", "n5209157430"),
    ("puglia:Pronto Soccorso -P.O. Veris Delli Ponti - Scorrano", "Ospedale Veris Delli Ponti", "GENERAL", "r4826396"),
    ("puglia:Pronto Soccorso -P.O. S. Giuseppe da Copertino - Copertino", "Ospedale San Giuseppe da Copertino", "GENERAL", "w286639998"),
    ("puglia:Pronto Soccorso - P.O. Vito Fazzi - Lecce", "Ospedale Vito Fazzi", "GENERAL", "n6450071807"),
    ("puglia:Pronto Soccorso Ospedale di Castellaneta", "Ospedale San Pio", "GENERAL", "r6299318"),
    ("puglia:Pronto Soccorso C/o Ospedale di Martina Franca", "Ospedale Valle d'Itria", "GENERAL", "w423181149"),
    ("puglia:Pronto Soccorso C/o Ospedale M. Giannuzzi - Manduria", "Ospedale Marianna Giannuzzi", "GENERAL", "n5218707677"),
    ("puglia:Pronto Soccorso C/o Ospedale SS. Annunziata - Taranto", "Ospedale Santissima Annunziata", "GENERAL", "n5218691574"),
    ("siena:scotte", "Policlinico Santa Maria alle Scotte", "GENERAL", "w47120406"),
    ("teramo:TERAMO", "Ospedale Giuseppe Mazzini", "GENERAL", "w120171255"),
    ("teramo:GIULIANOVA", "Ospedale Maria Santissima dello Splendore", "GENERAL", "r19581797"),
    ("teramo:ATRI", "Ospedale San Liberatore", "GENERAL", "w224748948"),
    ("toscanasudest:Sansepolcro", "Ospedale della Valtiberina", "GENERAL", "w156292406"),
    ("teramo:SANT'OMERO", "Ospedale Val Vibrata", "GENERAL", "w125433560"),
]
# Emergency rooms that no live service lists and OpenStreetMap has only as a hospital: name, kinds, OpenStreetMap object.
# That they have one, and their number, comes from the pages in contacts.tsv.
ADDED = [
    ("Ospedale degli Infermi", "GENERAL", "w325947930"),
    ("Ospedale Monsignor Giovanni Galliano", "GENERAL", "w58480196"),
    ("Ospedale Santi Antonio e Margherita", "GENERAL", "w204842663"),
    ("Ospedale Oftalmico Sperino", "EYE", "w294267544"),
    ("Ospedale Ramazzini", "GENERAL", "w208387971"),
    ("Ospedale Santa Maria Bianca", "GENERAL", "w208708456"),
    ("Ospedale di Vignola", "GENERAL", "w1168663864"),
    ("Ospedale Ercole Franchini", "GENERAL", "w378577214"),
    ("Ospedale Santa Maria", "GENERAL", "w180295772"),
    ("Ospedale unico della Val d'Arda", "GENERAL", "w609550819"),
    ("Ospedale di Castel San Giovanni, punto di primo intervento", "FIRST_AID", "w166406143"),
    ("Ospedale di Bobbio, punto di primo intervento", "FIRST_AID", "w792999939"),
    ("Ospedale Angioloni, punto di primo intervento", "FIRST_AID", "n10262240847"),
    ("Ospedale Nefetti, punto di primo intervento", "FIRST_AID", "n608646294"),
    ("Ospedale Versilia", "GENERAL", "w23716579"),
    ("Ospedale Sant'Antonio Abate", "GENERAL", "w226760138"),
    ("Ospedale Sant'Antonio Abate", "GENERAL", "w696057460"),
    ("Ospedale San Francesco, punto di primo intervento", "FIRST_AID", "w392770183"),
    ("Ospedale Santa Maria della Misericordia", "GENERAL", "w296103435"),
    ("Ospedale San Rocco", "GENERAL", "w205089708"),
    ("Ospedale Ave Gratia Plena", "GENERAL", "w738104626"),
    ("Ospedale Pineta Grande", "GENERAL", "n1759748613"),
    ("Ospedale Maria Santissima Addolorata", "GENERAL", "w103183804"),
    ("Ospedale Santa Maria della Speranza", "GENERAL", "w95077086"),
    ("Ospedale San Francesco d'Assisi", "GENERAL", "w1028110884"),
    ("Ospedale di Roccadaspide", "GENERAL", "w109237681"),
    ("Ospedale Sant'Ottone Frangipane", "GENERAL", "w783628912"),
    ("Ospedale Gabriele Criscuoli", "GENERAL", "w190699830"),
    ("Ospedale Agostino Landolfi", "GENERAL", "n13201107108"),
    ("Ospedale San Giovanni di Dio", "GENERAL", "w659293555"),
    ("Ospedale Anna Rizzoli", "GENERAL", "r3795656"),
    ("Ospedale Gaetanina Scotto", "GENERAL", "n4927419576"),
    ("Ospedale Santa Maria della Piet\u00e0", "GENERAL", "w1108923161"),
    ("Ospedale De Luca e Rossano, pronto soccorso pediatrico e ostetrico", "PEDIATRIC,OBSTETRIC", "w150393814"),
    ("Ospedale dei Pellegrini", "GENERAL", "n13786458210"),
    ("Ospedale Capilupi", "GENERAL", "w554936676"),
    ("Ospedale Madonna delle Grazie", "GENERAL", "w130775010"),
    ("Ospedale Papa Giovanni Paolo II", "GENERAL", "w393465513"),
    ("Ospedale San Giovanni", "GENERAL", "w244247088"),
    ("Casa Sollievo della Sofferenza", "GENERAL", "w303471848"),
    ("Azienda Ospedaliera Cardinale Giovanni Panico", "GENERAL", "w276706365"),
    ("Ospedale Giuseppe Jazzolino", "GENERAL", "w315516293"),
    ("Ospedale di Tropea", "GENERAL", "w562685801"),
    ("Ospedale San Bruno", "GENERAL", "w191374599"),
    ("Ospedale di Soverato", "GENERAL", "w220633494"),
    ("Ospedale di Soveria Mannelli", "GENERAL", "w329189737"),
    ("Ospedale San Giacomo d'Altopasso", "GENERAL", "w443991034"),
    ("Ospedale Fratelli Parlapiano", "GENERAL", "w1267932983"),
    ("Ospedale Maria Immacolata Longo", "GENERAL", "w499462768"),
    ("Ospedale Suor Cecilia Basarocco", "GENERAL", "w833894861"),
    ("Ospedale Santa Marta e Santa Venera", "GENERAL", "w1135955448"),
    ("Ospedale San Giovanni di Dio e Sant'Isidoro", "GENERAL", "w910627720"),
    ("Ospedale Castiglione Prestianni", "GENERAL", "w1135955451"),
    ("Ospedale Ferro Branciforti Capra", "GENERAL", "w739588776"),
    ("Ospedale Carlo Basilotta", "GENERAL", "w1094418143"),
    ("Ospedale Garibaldi Centro", "GENERAL", "w25010933"),
    ("Policlinico Gaspare Rodolico", "GENERAL", "w70064157"),
    ("Ospedale Piemonte", "GENERAL", "w151231619"),
]
# Those that fetch.py doesn't get: mapped as a building only (Cariati's without a name), or not a hospital
UNLISTED = {element: {"pos": pos, "address": address, "phone": ""} for element, pos, address in [
    ("w783629413", (39.489737, 16.958348), ""),
    ("w211715359", (42.053290, 13.427468), ""),
    ("r6299318", (40.634191, 16.934461), ""),
    ("w1248295885", (40.871174, 17.331161), "Contrada Lamalunga"),
    ("n4469708307", (40.720092, 8.553450), "Viale San Pietro 12"),
    ("n9969764818", (45.679114, 13.382564), "Via Buonarroti 10"),
    ("w156292406", (43.571320, 12.153447), "Viale Amintore Fanfani 101"),
    ("w109237681", (40.424615, 15.193942), ""),
    # Sessa Aurunca's isn't mapped: this is its street, Via Ospedale
    ("w205089708", (41.244448, 13.934877), ""),
]}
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
# Emergency rooms that a complete service leaves out all the same: Rome's dental hospital, and in Puglia those run by others than the region
MISSED = r"eastman|miulli|de bellis|sollievo|panico"
# Villages without a hospital, where out-of-hours doctors are mapped as an emergency room
NO_HOSPITAL = {"Arielli", "Forenza", "Fossa", "Francavilla al Mare", "Gagliano Aterno", "Lucoli"}
# Hospitals mapped with an emergency room that they no longer have: Fossombrone, Cagli, Catanzaro's Ciaccio-De Lellis
NO_LONGER = {"osm:w1094595160", "osm:n3887554332", "osm:w459071212"}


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


# Area codes of two and three digits; the others have four
SHORT_CODES = re.compile(r"0[26]|0(?:1[0159]|3[0159]|4[0159]|5[0159]|7[0159]|8[0159]|9[0159])")


def phone(text):
    """The first number in a text, as "0331 476111"."""
    digits = re.sub(r"\D", "", re.split(r"[;,]|\s/\s", text or "")[0])
    digits = re.sub(r"^(00)?39", "", digits) if re.match(r"\s*(\+|00)", text or "") else re.sub(r"^39(?=[0378].{7})", "", digits)
    if not digits:
        return ""
    code = SHORT_CODES.match(digits).group() if SHORT_CODES.match(digits) else digits[:4] if digits[0] == "0" else digits[:3]
    return code + " " + digits[len(code):]


def contacts():
    """What contacts.tsv has, by key: phone, website, where they were found."""
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), "contacts.tsv")
    with open(path, encoding="utf-8") as f:
        return {r["key"]: r for r in csv.DictReader((line for line in f if not line.startswith("#")), delimiter="\t", quoting=csv.QUOTE_NONE)}


# Where the ministry gives the address of the company's head office, or of another hospital
WRONG_ADDRESS = {
    "sardegna:14462", "sardegna:2683", "cosenza:142", "romagna:114-RC", "osm:w231820378", "osm:w265964568", "osm:w672670967", "osm:w98066993",
}

# OpenStreetMap's links to sites that are gone or no longer open to the public
DEAD_SITES = ("www.uslumbria1.gov.it", "www.aslto3.piemonte.it/info/", "www.aslnuoro.it/index.php", "www.info.asl2abruzzo.it")


class Ministry:
    """The addresses of public hospitals, for towns with just one."""

    def __init__(self, path):
        towns = {}
        with open(path, encoding="latin-1") as f:
            rows = list(csv.DictReader(f, delimiter=";"))
        latest = max(r["anno"] for r in rows)
        for r in rows:
            if r["anno"] == latest:
                towns.setdefault(self.plain(r["comune"]), {})[r["codice_struttura"]] = r["indirizzo"]
        self.addresses = {town: self.street(next(iter(found.values()))) for town, found in towns.items() if len(found) == 1}

    @staticmethod
    def plain(town):
        return re.sub(r"[^a-z]+", " ", unicodedata.normalize("NFD", town).encode("ascii", "ignore").decode().lower()).strip()

    @staticmethod
    def street(text):
        text = text.replace("`", "'").strip()
        text = re.sub(r"(?i)\bn[.\u00b0\u00ba]+\s*|,?\s*\bsnc\b", " ", text)
        text = re.sub(r"(?i)\b(v\.?le|p\.?zza|c\.?/?da|loc)\b\.?", lambda m: {"v": "viale", "p": "piazza", "c": "contrada", "l": "localit\u00e0"}[m.group()[0].lower()], text)
        text = re.sub(r"(?i)\bprov\.le\b", "provinciale", re.sub(r"(?i)\bl\.go\b", "largo", re.sub(r"(?i)\bc\.? da\b", "contrada", text)))
        text = re.sub(r"(?i)localita['\u2019]", "localit\u00e0", re.sub(r"([.,])(?=[^\W\d]{3})", r"\1 ", text))
        # First names after surnames, and the rest of what the column was too narrow for
        text = re.sub(r"(?i)\b(mazzini) (giuseppe)\b|\b(abbiate) (mario)\b", lambda m: "%s %s" % ((m[2], m[1]) if m[1] else (m[4], m[3])), text)
        text = re.sub(r"(?i)organizzazione mondiale della san$", "organizzazione mondiale della sanit\u00e0", re.sub(r"\s+C/VETRANO$| S\.( C)?$", "", text))
        text = re.sub(r"\s+", " ", text).strip(" ,-")
        small = re.compile(r"(?i)d(i|ei|el|ella|elle|egli|a)|in|e")
        words = [w if re.fullmatch("[IVX]{2,}", w) else w.lower() if i and small.fullmatch(w) else re.sub(r"[^\W\d]+", lambda m: m.group().capitalize(), w) for i, w in enumerate(text.split())]
        return re.sub(r",?\s*(?<=\D)(\d+(?:/\w+)?)$", r" \1", " ".join(words)).replace("D'I", "d'I")

    def address(self, r):
        return "" if r["key"] in WRONG_ADDRESS else self.addresses.get(self.plain(r["place"]["name"].split("/")[0]), "")


def live_rooms(folder):
    """key, name, kinds, position (or None), address, city, phone."""

    def load(name):
        return json.load(open(os.path.join(folder, name), encoding="utf-8"))

    for r in load("lombardia.json")["output"]:
        yield {"key": "lombardia:" + r["id"], "name": tidy(re.sub(r"\s+PS Generale$", "", r["nome"])), "kinds": osm.kinds(r["nome"]),
               "pos": (float(r["lat"]), float(r["lon"])), "address": tidy(r["indirizzo"] or ""), "phone": tidy(r.get("telefono") or "")}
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
            found = next((h for h in rooms + hospitals if h["key"] == "osm:" + element), None) or UNLISTED.get(element)
            if not found:
                print("NOT IN OSM", r["key"], element)
                continue
            r["pos"], r["from_osm"] = found["pos"], "osm:" + element
            r["address"], r["phone"], r["website"] = r.get("address") or found["address"], r.get("phone") or found["phone"], found.get("website", "")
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
            r["address"], r["phone"], r["website"] = best["address"], best["phone"], best["website"]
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
    for name, kinds, element in ADDED:
        found = next((h for h in hospitals if h["key"] == "osm:" + element), None) or UNLISTED.get(element)
        if not found:
            print("NOT IN OSM", name, element)
            continue
        r = {"website": "", **found, "key": "osm:" + element, "name": name, "kinds": kinds.split(","), "place": places.at(found["pos"])}
        near = [l["name"] for l in live if osm.distance(l["pos"], r["pos"]) < 500]
        if near:
            print("already in a live service:", name, "|", near)
            continue
        kept.append(r)
    added = [r["pos"] for r in kept]
    for r in rooms:
        place = r["place"]
        if place["name"] in NO_HOSPITAL or r["key"] in NO_LONGER or any(osm.distance(p, r["pos"]) < 500 for p in added):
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

    known, ministry = contacts(), Ministry(os.path.join(folder, "hospitals.csv"))
    for r in live + kept:
        found = known.pop(r["key"], {})
        r["phone"] = phone(found.get("phone") or r.get("phone"))
        r["website"] = found.get("website") or r.get("website", "")
        if any(dead in r["website"] for dead in DEAD_SITES):
            r["website"] = ""
        r["address"] = r.get("address") or ministry.address(r)
    for key in known:
        print("in contacts.tsv, not in the catalogue:", key)

    def write(name, items, extra):
        with open(os.path.join(out, name), "w", encoding="utf-8") as f:
            for r in sorted(items, key=lambda r: r["key"]):
                p = r["place"]
                row = [r["key"], tidy(r["name"]), ",".join(r["kinds"]), "%.5f" % r["pos"][0], "%.5f" % r["pos"][1], r.get("address", ""),
                       p["name"].split("/")[0], p["prov_acr"], r["phone"], r["website"]] + ([r["from_osm"]] if extra else [])
                f.write("\t".join(re.sub(r"\s+", " ", c) for c in row) + "\n")
        print(name, len(items), *("%s: %d" % (c, sum(bool(r[c]) for r in items)) for c in ("phone", "website", "address")))

    write("catalogue_osm.tsv", kept, False)
    write("catalogue_live.tsv", live, True)


if __name__ == "__main__":
    main(*sys.argv[1:3])
