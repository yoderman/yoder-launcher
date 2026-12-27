#!/usr/bin/env python3
"""Builds app/src/main/assets/us_stations.csv from the FCC's public station data.

  fm.txt, am.txt  https://transition.fcc.gov/fcc-bin/fmq?list=4 and .../amq?list=4
  facility.dat    facility.zip from the LMS database files at enterpriseefiling.fcc.gov

Usage: us_stations.py FOLDER_WITH_THOSE_FILES OUTPUT

Each line is kHz,call letters,latitude,longitude,reach in km. The reach is a rough
figure, only good for telling which of two stations on a frequency is likelier heard.
A relay transmitter is listed under the call letters of the station it repeats.
"""
import csv
import re
import sys

folder, output = sys.argv[1:]


def number(text, otherwise=0.0):
    found = re.match(r"\s*(-?[0-9.]+)", text)
    try:
        return float(found.group(1)) if found else otherwise
    except ValueError:
        return otherwise


def plain(call):
    return re.sub(r"-(FM|AM|LP)$", "", call)


calls, primary = {}, {}
csv.field_size_limit(10**7)
with open(f"{folder}/facility.dat", encoding="utf-8", errors="replace") as file:
    for row in csv.DictReader(file, delimiter="|", quoting=csv.QUOTE_NONE):
        facility = row["facility_id"]
        calls[facility] = row["callsign"]
        if row["primary_station"]:
            primary[facility] = row["primary_station"]

found = {}
for name, am in (("fm.txt", False), ("am.txt", True)):
    with open(f"{folder}/{name}", encoding="latin-1") as file:
        for line in file:
            field = [part.strip() for part in line.split("|")]
            if len(field) < 27 or field[9] != "LIC" or field[12] != "US":
                continue
            if am and field[6] == "Nighttime":
                continue
            khz = number(field[2])
            khz = round(khz if am else khz * 1000)
            facility = field[18]
            parent = calls.get(primary.get(facility, ""), "")
            call = plain(parent if parent and parent != "NEW" else field[1])
            if not call or call in ("NEW", "-"):
                continue
            lat = (number(field[20]) + number(field[21]) / 60 + number(field[22]) / 3600) * (-1 if field[19] == "S" else 1)
            lon = (number(field[24]) + number(field[25]) / 60 + number(field[26]) / 3600) * (-1 if field[23] == "W" else 1)
            if am:
                reach = 50 * max(number(field[14]), 0.05) ** 0.35
            else:
                power = max(number(field[14]), number(field[15]), 0.001)
                height = max(number(field[16]), number(field[17]), 30)
                reach = 4 * power ** 0.25 * height ** 0.4
            key = (khz, field[1], round(lat, 2), round(lon, 2))
            found[key] = max(found.get(key, ("", 0)), (call, round(reach)), key=lambda item: item[1])

with open(output, "w", newline="\n") as file:
    for (khz, _, lat, lon), (call, reach) in sorted(found.items()):
        file.write(f"{khz},{call},{lat},{lon},{reach}\n")
print(len(found), "stations")
