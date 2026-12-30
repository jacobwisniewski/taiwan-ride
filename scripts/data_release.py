"""Build versioned offline data assets, a manifest and an additive patch."""
import argparse, collections, hashlib, json, pathlib, shutil, sys, urllib.request, urllib.error

TAG = "data-v2"
FILES = {
    "categories": ("place-categories.json", "categories", ".json"),
    "routing": ("taiwan.pack", "routing", ".pack"),
    "heights": ("heights.bin", "heights", ".bin"),
    "grades": ("grades.bin", "grades", ".bin"),
    "overview": ("overview.json", "overview", ".json"),
    "places": ("places.jsonl", "places", ".jsonl"),
    "waypoints": ("waypoints.jsonl", "waypoints", ".jsonl"),
    "notes": ("place-notes.json", "notes", ".json"),
    "photos": ("place-photos.json", "photos", ".json"),
}
BASE_URL = "https://github.com/{repo}/releases/download/" + TAG + "/"


def digest(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest()


def file_info(path):
    return {"size": path.stat().st_size, "sha256": digest(path)}


def fetch(url):
    req = urllib.request.Request(url, headers={"User-Agent": "TaiwanRide-Data"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return r.read()


def previous(repo, prev_dir):
    if prev_dir:
        manifest_path = pathlib.Path(prev_dir) / "manifest.json"
        if not manifest_path.exists():
            return None, {}
        manifest = json.loads(manifest_path.read_text())
        old = {}
        for key in ("places", "waypoints", "notes", "photos"):
            path = pathlib.Path(prev_dir) / FILES[key][0]
            if not path.exists() and key in manifest.get("files", {}):
                asset = pathlib.Path(prev_dir) / manifest["files"][key]["asset"]
                if asset.exists():
                    path = asset
            if path.exists():
                old[key] = path
        return manifest, old
    base = BASE_URL.format(repo=repo)
    try:
        manifest = json.loads(fetch(base + "manifest.json"))
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None, {}
        raise
    old = {}
    for key in ("places", "waypoints", "notes", "photos"):
        info = manifest.get("files", {}).get(key)
        if not info:
            continue
        path = pathlib.Path(prev_dir or "/tmp") / (key + "-" + info["asset"])
        data = fetch(base + info["asset"])
        if hashlib.sha256(data).hexdigest() != info["sha256"]:
            raise ValueError("Previous asset checksum mismatch: " + info["asset"])
        path.write_bytes(data)
        old[key] = path
    return manifest, old


def additions(old_lines, new_lines):
    old_count = collections.Counter(old_lines)
    new_count = collections.Counter(new_lines)
    if old_count - new_count:
        return None
    added = []
    remaining = new_count - old_count
    for line in new_lines:
        if remaining[line] > 0:
            added.append(line)
            remaining[line] -= 1
    return added


def object_additions(old_obj, new_obj):
    for key, value in old_obj.items():
        if key not in new_obj or new_obj[key] != value:
            return None
    return {key: new_obj[key] for key in new_obj if key not in old_obj}


def build_patch(prev_manifest, old_paths, new_dir):
    if not prev_manifest:
        return None
    ops = []
    for key in ("places", "waypoints"):
        if key not in old_paths:
            return None
        old_lines = old_paths[key].read_text(encoding="utf-8").splitlines()
        new_lines = (new_dir / FILES[key][0]).read_text(encoding="utf-8").splitlines()
        added = additions(old_lines, new_lines)
        if added is None:
            return None
        if added:
            ops.append({"op": key, "lines": added})
    for key in ("notes", "photos"):
        if key not in old_paths:
            return None
        old_obj = json.loads(old_paths[key].read_text(encoding="utf-8"))
        new_obj = json.loads((new_dir / FILES[key][0]).read_text(encoding="utf-8"))
        added = object_additions(old_obj, new_obj)
        if added is None:
            return None
        if added:
            ops.append({"op": key, "entries": added})
    return ops if ops else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("data_dir", type=pathlib.Path)
    ap.add_argument("out_dir", type=pathlib.Path)
    ap.add_argument("--repo", default="jacobwisniewski/taiwan-ride")
    ap.add_argument("--previous-dir")
    args = ap.parse_args()

    for key, (name, _, _) in FILES.items():
        path = args.data_dir / name
        if not path.is_file():
            raise SystemExit(f"Missing data file: {path}")

    prev_manifest, old_paths = previous(args.repo, args.previous_dir)
    prev_version = int(prev_manifest.get("version", 0)) if prev_manifest else 0
    version = prev_version + 1
    assets = args.out_dir / "assets"
    assets.mkdir(parents=True, exist_ok=True)

    manifest = {"version": version, "files": {}}
    for key, (name, prefix, ext) in FILES.items():
        src = args.data_dir / name
        info = file_info(src)
        asset_name = f"{prefix}-{info['sha256'][:12]}{ext}"
        dst = assets / asset_name
        if not dst.exists():
            shutil.copyfile(src, dst)
        manifest["files"][key] = {
            "asset": asset_name,
            "size": info["size"],
            "sha256": info["sha256"],
        }

    ops = build_patch(prev_manifest, old_paths, args.data_dir)
    if ops:
        patch = args.out_dir / "patch.jsonl"
        patch.write_text(
            "".join(json.dumps(op, ensure_ascii=False, separators=(",", ":")) + "\n" for op in ops),
            encoding="utf-8",
        )
        info = file_info(patch)
        asset_name = f"patch-{prev_version}-{version}-{info['sha256'][:12]}.jsonl"
        dst = assets / asset_name
        if not dst.exists():
            shutil.copyfile(patch, dst)
        manifest["patch"] = {
            "from": prev_version,
            "to": version,
            "asset": asset_name,
            "size": info["size"],
            "sha256": info["sha256"],
        }

    (args.out_dir / "manifest.json").write_text(
        json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    print(json.dumps({"version": version, "patch": bool(ops), "assets": len(manifest["files"])}))


if __name__ == "__main__":
    main()
