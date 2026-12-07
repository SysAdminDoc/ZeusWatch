#!/usr/bin/env python3
"""Build the department outlines the Vigilance alert adapter looks a point up in.

Input: the department layer of IGN's ADMIN EXPRESS COG CARTO PE, published
under Licence Ouverte 2.0. IGN's Geoplateforme serves it without a key:
  https://data.geopf.fr/wfs/ows?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature&TYPENAMES=ADMINEXPRESS-COG-CARTO-PE.LATEST:departement&OUTPUTFORMAT=application/json&SRSNAME=EPSG:4326
Output: app/src/main/assets/france_departments.json

Only the 96 departments of mainland France and Corsica are kept, since those
are the ones a Meteo-France "metropole" Vigilance bulletin rates. Each ring is
a flat [lon, lat, lon, lat, ...] list without the closing point. Holes are
kept as rings of their own: the lookup counts crossings over every ring, so a
point inside an enclave falls out of the surrounding department.

Rings are thinned with Douglas-Peucker so the asset stays small. Each ring is
thinned on its own, so two neighbours can disagree about a shared border by up
to the tolerance. Islets smaller than the tolerance drop out; the lookup's
shore reach covers them.

Usage: python tools/build_france_departments.py departement.json
"""

import argparse
import json
import math
import pathlib
import sys

SOURCE_NAME = "IGN ADMIN EXPRESS COG CARTO PE, departement layer"
SOURCE_URL = (
    "https://www.data.gouv.fr/datasets/admin-express-admin-express-cog-admin-express-cog-carto-"
    "admin-express-cog-carto-pe-admin-express-cog-carto-plus-pe"
)
LICENSE = "Licence Ouverte 2.0"
OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/france_departments.json"
DEFAULT_TOLERANCE_METERS = 300.0
METERS_PER_LATITUDE_DEGREE = 110_570.0
METERS_PER_EQUATOR_LONGITUDE_DEGREE = 111_320.0
DECIMALS = 4  # about 11 m


def to_meters(ring):
    """Ring as flat-map metres, scaled at the ring's own latitude."""
    middle = sum(lat for _, lat in ring) / len(ring)
    scale = METERS_PER_EQUATOR_LONGITUDE_DEGREE * math.cos(math.radians(middle))
    return [(lon * scale, lat * METERS_PER_LATITUDE_DEGREE) for lon, lat in ring]


def segment_distance(point, start, end):
    px, py = point
    ax, ay = start
    dx, dy = end[0] - ax, end[1] - ay
    length = dx * dx + dy * dy
    if length == 0:
        return math.hypot(px - ax, py - ay)
    t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / length))
    return math.hypot(px - (ax + t * dx), py - (ay + t * dy))


def thin_line(points, first, last, tolerance, keep):
    """Douglas-Peucker between two kept points, without recursion."""
    stack = [(first, last)]
    while stack:
        start, end = stack.pop()
        worst, worst_distance = -1, tolerance
        for index in range(start + 1, end):
            distance = segment_distance(points[index], points[start], points[end])
            if distance > worst_distance:
                worst, worst_distance = index, distance
        if worst >= 0:
            keep.add(worst)
            stack.append((start, worst))
            stack.append((worst, end))


def thin_ring(ring, tolerance):
    """The ring's points worth keeping, or an empty list when it collapses."""
    points = to_meters(ring)
    # A closed ring has no natural ends, so anchor it on its first point and
    # the point farthest from that one.
    far = max(range(len(points)), key=lambda index: math.dist(points[0], points[index]))
    if far == 0:
        return []
    closed = points + [points[0]]
    keep = {0, far, len(points)}
    thin_line(closed, 0, far, tolerance, keep)
    thin_line(closed, far, len(points), tolerance, keep)
    kept = []
    for index in sorted(keep - {len(points)}):
        lon, lat = ring[index]
        rounded = (round(lon, DECIMALS), round(lat, DECIMALS))
        if not kept or kept[-1] != rounded:
            kept.append(rounded)
    if len(kept) > 1 and kept[0] == kept[-1]:
        kept.pop()
    return kept if len(kept) >= 3 else []


def rings_of(geometry, tolerance):
    polygons = geometry["coordinates"] if geometry["type"] == "MultiPolygon" else [geometry["coordinates"]]
    for polygon in polygons:
        for ring in polygon:
            points = [(lon, lat) for lon, lat, *_ in (ring[:-1] if ring[0] == ring[-1] else ring)]
            if len(points) < 3:
                continue
            kept = thin_ring(points, tolerance)
            if kept:
                yield [value for point in kept for value in point]


def main():
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("source", type=pathlib.Path, help="the department layer as GeoJSON")
    parser.add_argument("--output", type=pathlib.Path, default=OUTPUT)
    parser.add_argument("--tolerance", type=float, default=DEFAULT_TOLERANCE_METERS, help="metres")
    args = parser.parse_args()

    source = json.loads(args.source.read_text(encoding="utf-8"))
    departments = []
    for feature in source["features"]:
        code = feature["properties"]["code_insee"]
        if len(code) != 2:
            continue  # overseas departments have their own bulletins
        departments.append(
            {
                "code": code,
                "name": feature["properties"]["nom_officiel"],
                "rings": list(rings_of(feature["geometry"], args.tolerance)),
            }
        )
    departments.sort(key=lambda department: department["code"])
    if len(departments) != 96:
        sys.exit(f"expected 96 departments, found {len(departments)}")
    empty = [department["code"] for department in departments if not department["rings"]]
    if empty:
        sys.exit(f"departments left without an outline: {empty}")

    lines = ",\n".join(
        json.dumps(department, ensure_ascii=False, separators=(",", ":")) for department in departments
    )
    header = json.dumps(
        {"source": SOURCE_NAME, "sourceUrl": SOURCE_URL, "license": LICENSE},
        ensure_ascii=False,
        separators=(",", ":"),
    )
    args.output.write_text(header[:-1] + ',"departments":[\n' + lines + "\n]}\n", encoding="utf-8", newline="\n")
    points = sum(len(ring) // 2 for department in departments for ring in department["rings"])
    rings = sum(len(department["rings"]) for department in departments)
    print(
        f"wrote {args.output} ({args.output.stat().st_size} bytes, {len(departments)} departments, "
        f"{rings} rings, {points} points)"
    )


if __name__ == "__main__":
    main()
