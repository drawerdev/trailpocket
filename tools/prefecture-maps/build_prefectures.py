#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
TrailPocket Prefecture-Split Offline Map Builder
-----------------------------------------------
Builds buffered prefecture-level Mapsforge (.map) files from a single cached
Geofabrik extract (`japan-latest.osm.pbf`), embedding:
  - Boundary overlap buffer (default 4.0 km) + complete ways (`--strategy=complete_ways`)
    so cross-border offline routes work when neighboring prefectures are installed
  - Data snapshot date (e.g., `Data date: YYYY-MM-DD`) and
    `© OpenStreetMap contributors (ODbL 1.0)` inside Mapsforge file headers
  - SHA256SUMS.txt and manifest.json for download authenticity verification
"""

import argparse
import datetime
import hashlib
import json
import math
import os
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request

DEFAULT_SOURCE_URL = "https://download.geofabrik.de/asia/japan-latest.osm.pbf"
DEFAULT_USER_AGENT = "TrailPocket-PrefectureBuilder/1.0 (+https://github.com/drawerdev/trailpocket; offline-map-builder)"
KM_PER_DEGREE_LAT = 111.32


def expand_bbox_with_buffer(bbox, buffer_km):
    """Expand [min_lon, min_lat, max_lon, max_lat] outward by buffer_km."""
    min_lon, min_lat, max_lon, max_lat = bbox
    mid_lat = 0.5 * (min_lat + max_lat)
    cos_lat = max(0.2, math.cos(math.radians(mid_lat)))
    d_lat = buffer_km / KM_PER_DEGREE_LAT
    d_lon = buffer_km / (KM_PER_DEGREE_LAT * cos_lat)
    return [
        round(max(-180.0, min_lon - d_lon), 6),
        round(max(-85.0, min_lat - d_lat), 6),
        round(min(180.0, max_lon + d_lon), 6),
        round(min(85.0, max_lat + d_lat), 6),
    ]


def write_poly_file(slug, buffered_bbox, poly_path):
    """Write an Osmosis/Osmium .poly polygon covering the buffered bounding box."""
    min_lon, min_lat, max_lon, max_lat = buffered_bbox
    lines = [
        slug,
        "1",
        f"   {min_lon:.6f}   {min_lat:.6f}",
        f"   {max_lon:.6f}   {min_lat:.6f}",
        f"   {max_lon:.6f}   {max_lat:.6f}",
        f"   {min_lon:.6f}   {max_lat:.6f}",
        f"   {min_lon:.6f}   {min_lat:.6f}",
        "END",
        "END",
        "",
    ]
    with open(poly_path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(lines))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        while True:
            chunk = fh.read(1024 * 1024)
            if not chunk:
                break
            h.update(chunk)
    return h.hexdigest()


def humble_fetch_pbf(source_url, cache_dir, min_cache_hours=24, offline=False):
    """
    Download Geofabrik PBF humbly using conditional HTTP headers (ETag / If-Modified-Since),
    explicit User-Agent, redirect following (urllib handles 301/302/307/308), and local cache TTL.
    Never issues parallel concurrent downloads.
    """
    os.makedirs(cache_dir, exist_ok=True)
    pbf_path = os.path.join(cache_dir, "japan-latest.osm.pbf")
    meta_path = os.path.join(cache_dir, "japan-latest.meta.json")

    meta = {}
    if os.path.exists(meta_path):
        try:
            with open(meta_path, "r", encoding="utf-8") as fh:
                meta = json.load(fh)
        except Exception:
            meta = {}

    if os.path.exists(pbf_path) and os.path.getsize(pbf_path) > 0:
        if offline:
            print(f"[cache] --offline enabled; using cached {pbf_path}")
            return pbf_path, meta
        fetched_at = meta.get("fetched_epoch", 0)
        age_hours = (time.time() - fetched_at) / 3600.0
        if age_hours < min_cache_hours:
            print(f"[cache] cached PBF is {age_hours:.1f}h old (< {min_cache_hours}h); skipping network fetch")
            return pbf_path, meta

    if offline:
        raise RuntimeError(f"--offline specified but cached PBF not found at {pbf_path}")

    headers = {"User-Agent": DEFAULT_USER_AGENT}
    if os.path.exists(pbf_path):
        if meta.get("etag"):
            headers["If-None-Match"] = meta["etag"]
        if meta.get("last_modified"):
            headers["If-Modified-Since"] = meta["last_modified"]

    print(f"[fetch] Conditional GET {source_url}")
    req = urllib.request.Request(source_url, headers=headers)
    tmp_path = pbf_path + ".part"
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            with open(tmp_path, "wb") as out:
                shutil.copyfileobj(resp, out, length=1024 * 1024)
            os.replace(tmp_path, pbf_path)
            meta = {
                "source_url": resp.geturl(),
                "etag": resp.headers.get("ETag", ""),
                "last_modified": resp.headers.get("Last-Modified", ""),
                "fetched_epoch": time.time(),
                "fetched_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            }
            with open(meta_path, "w", encoding="utf-8") as fh:
                json.dump(meta, fh, indent=2)
    except urllib.error.HTTPError as err:
        if os.path.exists(tmp_path):
            os.remove(tmp_path)
        if err.code == 304 and os.path.exists(pbf_path):
            print("[fetch] 304 Not Modified; reusing cached PBF")
            meta["fetched_epoch"] = time.time()
            with open(meta_path, "w", encoding="utf-8") as fh:
                json.dump(meta, fh, indent=2)
        else:
            raise
    return pbf_path, meta


def read_snapshot_date(pbf_path, meta):
    """Determine data snapshot date (YYYY-MM-DD) from osmium fileinfo, HTTP Last-Modified, or UTC today."""
    osmium_bin = shutil.which("osmium")
    if osmium_bin and os.path.exists(pbf_path):
        try:
            out = subprocess.check_output(
                [osmium_bin, "fileinfo", "-g", "header.option.osmosis_replication_timestamp", pbf_path],
                stderr=subprocess.DEVNULL,
                text=True,
            ).strip()
            if len(out) >= 10 and out[4] == "-":
                return out[:10]
        except Exception:
            pass
    last_mod = meta.get("last_modified", "")
    if last_mod:
        try:
            dt = datetime.datetime.strptime(last_mod, "%a, %d %b %Y %H:%M:%S %Z")
            return dt.strftime("%Y-%m-%d")
        except Exception:
            pass
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")


def run_build(args):
    script_dir = os.path.dirname(os.path.abspath(__file__))
    config_path = os.path.join(script_dir, "prefectures.json")
    with open(config_path, "r", encoding="utf-8") as fh:
        config = json.load(fh)

    buffer_km = args.buffer_km if args.buffer_km is not None else float(config.get("buffer_km_default", 4.0))
    all_prefs = config["prefectures"]
    selected_codes = set([c.strip() for c in args.codes.split(",") if c.strip()]) if args.codes else None
    prefs = [p for p in all_prefs if selected_codes is None or p["code"] in selected_codes or p["slug"] in selected_codes]
    if not prefs:
        raise ValueError("No matching prefectures selected.")

    os.makedirs(args.out_dir, exist_ok=True)
    poly_dir = os.path.join(args.work_dir, "polys")
    sub_pbf_dir = os.path.join(args.work_dir, "pbf")
    os.makedirs(poly_dir, exist_ok=True)
    os.makedirs(sub_pbf_dir, exist_ok=True)

    meta = {}
    pbf_path = os.path.join(args.cache_dir, "japan-latest.osm.pbf")
    if not args.dry_run:
        pbf_path, meta = humble_fetch_pbf(args.source_url, args.cache_dir, args.cache_hours, args.offline)
    snapshot_date = args.date or read_snapshot_date(pbf_path, meta)
    header_comment = f"Data date: {snapshot_date} | © OpenStreetMap contributors (ODbL 1.0) | Buffer: {buffer_km:.1f}km"

    if not args.dry_run:
        for tool in ("osmium", "osmosis"):
            if not shutil.which(tool):
                raise RuntimeError(f"Required CLI tool '{tool}' not found in PATH.")

    manifest_entries = []
    sha_lines = []

    for pref in prefs:
        slug = pref["slug"]
        buffered_bbox = expand_bbox_with_buffer(pref["bbox"], buffer_km)
        poly_path = os.path.join(poly_dir, f"{slug}.poly")
        write_poly_file(slug, buffered_bbox, poly_path)

        sub_pbf = os.path.join(sub_pbf_dir, f"{slug}.osm.pbf")
        out_map = os.path.join(args.out_dir, f"{slug}.map")

        extract_cmd = [
            "osmium", "extract",
            "--strategy=complete_ways",
            "-p", poly_path,
            pbf_path,
            "-o", sub_pbf,
            "--overwrite",
        ]
        # Mapsforge map-writer expects minLat,minLon,maxLat,maxLon bbox and embeds comment/date metadata
        writer_bbox = f"{buffered_bbox[1]:.6f},{buffered_bbox[0]:.6f},{buffered_bbox[3]:.6f},{buffered_bbox[2]:.6f}"
        osmosis_cmd = [
            "osmosis",
            "--read-pbf", f"file={sub_pbf}",
            "--mapfile-writer",
            f"file={out_map}",
            f"bbox={writer_bbox}",
            "type=hd",
            f"comment={header_comment}",
            "preferred-languages=ja,en",
            f"tag-conf-file={os.path.join(script_dir, 'tag-mapping.xml')}",
        ]

        if args.dry_run:
            print(f"[dry-run] {slug}: poly={poly_path} bbox={buffered_bbox}")
            print(f"          comment='{header_comment}'")
            manifest_entries.append({
                "code": pref["code"],
                "slug": slug,
                "name_ja": pref["name_ja"],
                "name_en": pref["name_en"],
                "filename": f"{slug}.map",
                "buffered_bbox": buffered_bbox,
                "buffer_km": buffer_km,
                "data_date": snapshot_date,
                "license": "ODbL 1.0 (© OpenStreetMap contributors)",
                "sha256": None,
                "size_bytes": None,
            })
        else:
            print(f"[extract] {slug} (buffer {buffer_km:.1f} km)...")
            subprocess.check_call(extract_cmd)
            print(f"[mapfile-writer] {slug} -> {out_map}")
            subprocess.check_call(osmosis_cmd)
            digest = sha256_file(out_map)
            size_bytes = os.path.getsize(out_map)
            sha_lines.append(f"{digest}  {slug}.map")
            manifest_entries.append({
                "code": pref["code"],
                "slug": slug,
                "name_ja": pref["name_ja"],
                "name_en": pref["name_en"],
                "filename": f"{slug}.map",
                "buffered_bbox": buffered_bbox,
                "buffer_km": buffer_km,
                "data_date": snapshot_date,
                "license": "ODbL 1.0 (© OpenStreetMap contributors)",
                "sha256": digest,
                "size_bytes": size_bytes,
            })

    manifest = {
        "schema_version": 1,
        "generated_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "data_date": snapshot_date,
        "update_policy": "irregular (不定期更新)",
        "buffer_km": buffer_km,
        "attribution": "© OpenStreetMap contributors (ODbL 1.0)",
        "prefectures": manifest_entries,
    }
    manifest_path = os.path.join(args.out_dir, "manifest.json")
    with open(manifest_path, "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, ensure_ascii=False, indent=2)

    if sha_lines:
        sums_path = os.path.join(args.out_dir, "SHA256SUMS.txt")
        with open(sums_path, "w", encoding="utf-8") as fh:
            fh.write("\n".join(sha_lines) + "\n")
    print(f"[done] Wrote manifest ({len(manifest_entries)} prefectures) to {manifest_path}")


def main():
    parser = argparse.ArgumentParser(description="Build TrailPocket buffered prefecture Mapsforge .map files.")
    parser.add_argument("--source-url", default=DEFAULT_SOURCE_URL, help="Geofabrik Japan PBF URL")
    parser.add_argument("--cache-dir", default="./cache", help="Directory holding cached PBF and HTTP metadata")
    parser.add_argument("--work-dir", default="./work", help="Scratch directory for .poly and extracted .osm.pbf")
    parser.add_argument("--out-dir", default="./dist", help="Output directory for .map, SHA256SUMS.txt, manifest.json")
    parser.add_argument("--buffer-km", type=float, default=None, help="Boundary overlap buffer in km (default 4.0)")
    parser.add_argument("--cache-hours", type=float, default=24.0, help="Skip network check if cache newer than N hours")
    parser.add_argument("--codes", default=None, help="Comma-separated prefecture codes/slugs (default: all 47)")
    parser.add_argument("--date", default=None, help="Override data date YYYY-MM-DD")
    parser.add_argument("--offline", action="store_true", help="Do not touch network; use cached PBF only")
    parser.add_argument("--dry-run", action="store_true", help="Generate buffered .poly and manifest without running tools")
    args = parser.parse_args()
    run_build(args)


if __name__ == "__main__":
    sys.exit(main())
