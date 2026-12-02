#!/usr/bin/env python3
"""
Updates SHA-256 and SHA-1 checksums and release URLs in manifest.xml and modules/manifest.json
from the freshly built files in build/distributions/.

GitHub Releases sanitizes '+' in uploaded mod filenames (e.g. '3.3.2+1.21.11.jar' -> '3.3.2.1.21.11.jar'),
so each distribution file is indexed by both its raw filename and its '+'->'.' sanitized name.
"""
from __future__ import annotations

import datetime
import hashlib
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ET


def roulette_release_url(version: str) -> str:
    return f"https://github.com/TIS199/GameCraft/releases/download/v{version}/roulette.jar"


def digest_file(path: pathlib.Path) -> tuple[str, str]:
    h256 = hashlib.sha256()
    h1 = hashlib.sha1()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(65536), b""):
            h256.update(chunk)
            h1.update(chunk)
    return h256.hexdigest(), h1.hexdigest()


def build_hash_map(dist_dir: pathlib.Path) -> dict[str, tuple[str, str]]:
    hashes: dict[str, tuple[str, str]] = {}
    for file in sorted(dist_dir.iterdir()):
        if not file.is_file():
            continue
        digests = digest_file(file)
        hashes[file.name] = digests
        sanitized = file.name.replace("+", ".")
        hashes[sanitized] = digests
    return hashes


def update_manifest_xml(manifest_path: pathlib.Path, hashes: dict[str, tuple[str, str]], version: str) -> int:
    text = manifest_path.read_text(encoding="utf-8")
    now_iso = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    text = re.sub(r'updatedAt="[^"]+"', f'updatedAt="{now_iso}"', text, count=1)

    if version and "roulette.jar" in hashes and ET.fromstring(text).find("./modules/module[@id='roulette']") is None:
        sha256_hex, sha1_hex = hashes["roulette.jar"]
        entry = (
            '        <module id="roulette" name="Roulette" latest="0.1.0" '
            'description="Single-zero roulette with an automated dealer, bots, and host settings">\n'
            '            <version id="0.1.0" apiVersion="1"\n'
            f'                     url="{roulette_release_url(version)}"\n'
            f'                     sha256="{sha256_hex}"\n'
            f'                     sha1="{sha1_hex}"/>\n'
            '        </module>\n'
        )
        text = text.replace("    </modules>", entry + "    </modules>", 1)

    updated = 0
    tag_re = re.compile(r"<([A-Za-z][A-Za-z0-9]*)\b([^>]*?)/>", re.DOTALL)

    def repl(match: re.Match[str]) -> str:
        nonlocal updated
        tag_name, attrs = match.group(1), match.group(2)
        url_m = re.search(r'url="([^"]+)"', attrs)
        if not url_m:
            return match.group(0)
        url = url_m.group(1)
        filename = url.rsplit("/", 1)[-1]
        if filename not in hashes:
            return match.group(0)
        sha256_hex, sha1_hex = hashes[filename]
        new_attrs = attrs
        if 'sha256="' in new_attrs:
            new_attrs = re.sub(r'sha256="[^"]*"', f'sha256="{sha256_hex}"', new_attrs)
        if 'sha1="' in new_attrs:
            new_attrs = re.sub(r'sha1="[^"]*"', f'sha1="{sha1_hex}"', new_attrs)
        if version:
            new_attrs = re.sub(r'/releases/download/v[^/]+/', f'/releases/download/v{version}/', new_attrs)
        updated += 1
        return f"<{tag_name}{new_attrs}/>"

    text = tag_re.sub(repl, text)
    # Validate well-formed XML before writing
    ET.fromstring(text)
    manifest_path.write_text(text, encoding="utf-8")
    return updated


def update_modules_json(json_path: pathlib.Path, hashes: dict[str, tuple[str, str]], version: str) -> int:
    data = json.loads(json_path.read_text(encoding="utf-8"))
    modules = data.get("modules", [])
    if version and "roulette.jar" in hashes and not any(module.get("id") == "roulette" for module in modules):
        modules.append({
            "id": "roulette",
            "version": "0.1.0",
            "url": roulette_release_url(version),
            "sha256": hashes["roulette.jar"][0],
        })
    updated = 0
    for mod in modules:
        url = mod.get("url", "")
        filename = url.rsplit("/", 1)[-1]
        if version:
            mod["url"] = re.sub(r'/releases/download/v[^/]+/', f'/releases/download/v{version}/', url)
        if filename in hashes:
            mod["sha256"] = hashes[filename][0]
            updated += 1
    json_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    return updated


def main() -> int:
    repo_root = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else pathlib.Path(".")
    version = sys.argv[2].lstrip("v") if len(sys.argv) > 2 else ""
    dist_dir = repo_root / "build" / "distributions"
    if not dist_dir.is_dir():
        print(f"ERROR: Distribution directory not found: {dist_dir}", file=sys.stderr)
        return 1

    hashes = build_hash_map(dist_dir)
    xml_count = update_manifest_xml(repo_root / "manifest.xml", hashes, version)
    json_count = update_modules_json(repo_root / "modules" / "manifest.json", hashes, version)
    print(f"Updated {xml_count} artifact entries in manifest.xml and {json_count} entries in modules/manifest.json.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
