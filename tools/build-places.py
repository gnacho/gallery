#!/usr/bin/env python3
"""Builds app/src/main/assets/places from GeoNames (https://www.geonames.org, CC BY 4.0).

Usage: tools/build-places.py <folder with cities1000.zip and alternateNamesV2.zip>
Both files come from https://download.geonames.org/export/dump/

cities.bin   number of places (int32), then one column after another, all big endian:
             latitude and longitude in thousandths of a degree (int32), reach in tenths of a km (uint8).
             Sorted by latitude.
names.txt    one name per line, in the same order.
<lang>.txt   "line number, tab, name" for the places that are called otherwise in that language.
"""
import io
import math
import struct
import sys
import zipfile
from pathlib import Path

LANGUAGES = ("ca", "de", "en", "es", "fr", "it", "pt")
# Where each language is spoken. Elsewhere, a name that is not the preferred one is only used for large towns:
# small ones have old or odd names.
HOME = {
    "ca": {"ES", "AD", "FR", "IT"}, "de": {"DE", "AT", "CH", "LI", "LU"}, "en": {"GB", "IE", "US", "CA", "AU", "NZ"},
    "es": {"ES"}, "fr": {"FR", "BE", "CH", "LU", "CA"}, "it": {"IT", "CH"}, "pt": {"PT", "BR"},
}
LARGE = 50_000
# Parts of a town, and places that are no longer there.
SKIPPED = {"PPLX", "PPLH", "PPLQ", "PPLW", "PPLCH"}
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/places"


def rows(folder, name):
    with zipfile.ZipFile(Path(folder) / f"{name}.zip") as archive, archive.open(f"{name}.txt") as file:
        for line in io.TextIOWrapper(file, encoding="utf-8", newline="\n"):
            yield line.rstrip("\n").split("\t")


def reach(population):
    """How far a town goes from its center. It is a guess from its population, in tenths of a km."""
    return min(120, round(0.05 * math.sqrt(population)))


def main(folder):
    places = [r for r in rows(folder, "cities1000") if r[7] not in SKIPPED]
    places.sort(key=lambda r: (round(float(r[4]) * 1000), round(float(r[5]) * 1000), int(r[0])))
    index = {r[0]: i for i, r in enumerate(places)}
    names = [r[1] for r in places]

    found = {language: {} for language in LANGUAGES}
    for r in rows(folder, "alternateNamesV2"):
        if r[2] in found and r[1] in index:
            preferred, _, colloquial, historic = (r[4:8] + [""] * 4)[:4]
            if not colloquial and not historic and r[3].strip():
                found[r[2]].setdefault(index[r[1]], []).append((preferred != "1", int(r[0]), r[3].strip()))

    OUT.mkdir(parents=True, exist_ok=True)
    with open(OUT / "cities.bin", "wb") as file:
        file.write(struct.pack(">i", len(places)))
        for column in (4, 5):
            file.write(b"".join(struct.pack(">i", round(float(r[column]) * 1000)) for r in places))
        file.write(bytes(reach(int(r[14] or 0)) for r in places))
    (OUT / "names.txt").write_text("\n".join(names) + "\n", encoding="utf-8")
    for language, known in found.items():
        lines = []
        for i, options in sorted(known.items()):
            options.sort()
            if options[0][0] and places[i][8] not in HOME[language] and int(places[i][14] or 0) < LARGE:
                continue
            # Without a preferred one, the name of the list is as good as any other.
            best = options[0][2] if not options[0][0] or all(o[2] != names[i] for o in options) else names[i]
            if best != names[i]:
                lines.append(f"{i}\t{best}\n")
        (OUT / f"{language}.txt").write_text("".join(lines), encoding="utf-8")
        print(language, len(lines))
    print("places", len(places))


main(sys.argv[1])
