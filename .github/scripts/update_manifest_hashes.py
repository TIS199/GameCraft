#!/usr/bin/env python3
"""
Updates SHA-256 and SHA-1 checksums, versions, announcements, and release URLs in
manifest.xml and modules/manifest.json from the freshly built files in build/distributions/.

Supports both stable main releases and development-branch pre-releases (with commit IDs
embedded in the version string, e.g. '3.3.3-feat-roulette.g7995bc5').

GitHub Releases (`gh release create` / `gh release upload`) URL-encodes '+' in uploaded
mod filenames as '%2B' (e.g. '3.3.3+1.21.11.jar' -> '3.3.3%2B1.21.11.jar'), so each
distribution file is indexed by its raw '+', '%2B', and '.' variants, and manifest URLs
are normalized to the live '%2B' GitHub Releases download URL.
"""
from __future__ import annotations

import argparse
import datetime
import hashlib
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ET
from xml.sax.saxutils import escape as xml_escape

REPO_DOWNLOAD_BASE = "https://github.com/TIS199/GameCraft/releases/download"
REPO_TAG_BASE = "https://github.com/TIS199/GameCraft/releases/tag"

KNOWN_MODULES: dict[str, tuple[str, str, str]] = {
    "chess": ("Chess", "0.2.0", "Classic 8x8 Chess with Stockfish UCI engine"),
    "checkers": ("Checkers", "0.1.0", "8x8 Checkers with forced captures and multi-jumps"),
    "ludo": ("Ludo", "0.1.0", "2-4 player Ludo with optional 2v2 teams"),
    "chinese-checkers": ("Chinese Checkers", "0.1.0", "2-6 player hexagram star marble strategy"),
    "monopoly": ("Monopoly", "0.1.0", "2-6 player classic property trading board game"),
    "uno": ("UNO", "0.1.0", "2-10 player UNO card game with wilds and UNO calls"),
    "solitaire": ("Solitaire", "0.1.0", "Solo Klondike Solitaire (Draw-1 and Draw-3)"),
    "sudoku": ("Sudoku", "0.1.0", "1-9 player 9x9 Sudoku puzzle and multiplayer race"),
    "blackjack": (
        "Blackjack",
        "0.1.0",
        "1-6 player Casino Blackjack with customizable rounds, bankroll, soft-17, shoe decks, and surrender",
    ),
    "roulette": (
        "Roulette",
        "0.1.0",
        "Single-zero roulette with an automated dealer, bots, and host settings",
    ),
}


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
        hashes[file.name.replace("+", "%2B")] = digests
        hashes[file.name.replace("+", ".")] = digests
    return hashes


def discover_game_module_jars(dist_dir: pathlib.Path) -> list[str]:
    """Returns sorted game module IDs (e.g. ['blackjack', 'chess', ..., 'roulette']) found in dist_dir."""
    found: list[str] = []
    for file in sorted(dist_dir.iterdir()):
        if not file.is_file() or file.suffix != ".jar":
            continue
        name = file.name
        if name == "GameCraft.jar" or name.startswith("gamecraft-") or name.startswith("gc-"):
            continue
        found.append(file.stem)
    return found


def module_metadata(module_id: str) -> tuple[str, str, str]:
    if module_id in KNOWN_MODULES:
        return KNOWN_MODULES[module_id]
    display = " ".join(part.capitalize() for part in module_id.split("-"))
    return display, "0.1.0", f"GameCraft {display} game module"


def rewrite_release_filename(filename: str, version: str) -> str:
    if not version:
        return filename
    mod_m = re.match(
        r"^(gamecraft-(?:fabric|neoforge)-([0-9.]+))-.+?(?:\+|%2B|\.)\2\.jar$",
        filename,
    )
    if mod_m:
        prefix, mc = mod_m.group(1), mod_m.group(2)
        return f"{prefix}-{version}%2B{mc}.jar"
    if re.match(r"^gamecraft-api-[^/]+\.jar$", filename):
        return f"gamecraft-api-{version}.jar"
    return filename


def normalize_tag(version: str, tag: str) -> str:
    if tag:
        return tag if tag.startswith("v") else f"v{tag}"
    return f"v{version}" if version else ""


def update_announcement(text: str, version: str, tag: str, branch: str, commit: str, prerelease: bool, module_count: int) -> str:
    if not version or not tag:
        return text
    ann_re = re.compile(r"(<announcement\b[^>]*>)(.*?)(</announcement>)", re.DOTALL)
    m = ann_re.search(text)
    if not m:
        return text

    open_tag, body, close_tag = m.group(1), m.group(2), m.group(3)
    tag_url = f"{REPO_TAG_BASE}/{tag}"

    if prerelease:
        ann_id = f"prerelease-{re.sub(r'[^a-zA-Z0-9._-]+', '-', version)}"
        branch_label = f" ({branch})" if branch and branch != "main" else ""
        commit_label = f" @ {commit}" if commit else ""
        title = xml_escape(f"GameCraft {version} Pre-release{branch_label}", {'"': "&quot;"})
        open_tag = re.sub(r'id="[^"]*"', lambda _: f'id="{ann_id}"', open_tag, count=1)
        open_tag = re.sub(r'level="[^"]*"', 'level="info"', open_tag, count=1)
        open_tag = re.sub(r'minVersion="[^"]*"', 'minVersion=""', open_tag, count=1)
        open_tag = re.sub(r'title="[^"]*"', lambda _: f'title="{title}"', open_tag, count=1)
        open_tag = re.sub(r'url="[^"]*"', lambda _: f'url="{tag_url}"', open_tag, count=1)
        new_body = (
            f"\n            Development pre-release build from branch {xml_escape(branch or 'dev')}{xml_escape(commit_label)} "
            f"with {module_count} official game modules. Report issues or feedback on GitHub!\n        "
        )
        return text[:m.start()] + open_tag + new_body + close_tag + text[m.end():]

    ann_id = f"welcome-{version}"
    title = xml_escape(f"GameCraft {version} Ready!", {'"': "&quot;"})
    open_tag = re.sub(r'id="[^"]*"', lambda _: f'id="{ann_id}"', open_tag, count=1)
    open_tag = re.sub(r'minVersion="[^"]*"', lambda _: f'minVersion="{version}"', open_tag, count=1)
    open_tag = re.sub(r'title="[^"]*"', lambda _: f'title="{title}"', open_tag, count=1)
    open_tag = re.sub(r'url="[^"]*"', lambda _: f'url="{tag_url}"', open_tag, count=1)
    return text[:m.start()] + open_tag + body + close_tag + text[m.end():]


def update_manifest_xml(
    manifest_path: pathlib.Path,
    dist_dir: pathlib.Path,
    hashes: dict[str, tuple[str, str]],
    version: str,
    tag: str,
    branch: str,
    commit: str,
    prerelease: bool,
) -> int:
    text = manifest_path.read_text(encoding="utf-8")
    now_iso = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    today = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")
    text = re.sub(r'updatedAt="[^"]+"', f'updatedAt="{now_iso}"', text, count=1)

    release_tag = normalize_tag(version, tag)

    if version:
        text = re.sub(
            r'(<core\b[^>]*?latest=")[^"]+("[^>]*?recommended=")[^"]+(")',
            lambda m: f"{m.group(1)}{version}{m.group(2)}{version}{m.group(3)}",
            text,
            count=1,
        )
        text = re.sub(
            r'(<release\b[^>]*?version=")[^"]+(")',
            lambda m: f"{m.group(1)}{version}{m.group(2)}",
            text,
            count=1,
        )
        text = re.sub(
            r'(<release\b[^>]*?releaseDate=")[^"]+(")',
            lambda m: f"{m.group(1)}{today}{m.group(2)}",
            text,
            count=1,
        )
        if prerelease:
            branch_note = f"branch {branch}" if branch else "development branch"
            commit_note = f" (commit {commit})" if commit else ""
            pre_changelog = xml_escape(
                f"Pre-release {version} built from {branch_note}{commit_note}.",
                {'"': "&quot;"},
            )
            text = re.sub(
                r'(<release\b[^>]*?changelog=")[^"]*(")',
                lambda m: f"{m.group(1)}{pre_changelog}{m.group(2)}",
                text,
                count=1,
            )

    # Auto-add any game module JAR built in build/distributions/ that isn't yet listed in manifest.xml
    discovered = discover_game_module_jars(dist_dir)
    if release_tag:
        parsed_root = ET.fromstring(text)
        existing_ids = {el.attrib.get("id", "") for el in parsed_root.findall("./modules/module")}
        additions = []
        for mod_id in discovered:
            jar_name = f"{mod_id}.jar"
            if mod_id in existing_ids or jar_name not in hashes:
                continue
            display_name, mod_ver, desc = module_metadata(mod_id)
            sha256_hex, sha1_hex = hashes[jar_name]
            desc_escaped = xml_escape(desc, {'"': "&quot;"})
            additions.append(
                f'        <module id="{xml_escape(mod_id)}" name="{xml_escape(display_name)}" latest="{xml_escape(mod_ver)}" '
                f'description="{desc_escaped}">\n'
                f'            <version id="{xml_escape(mod_ver)}" apiVersion="1"\n'
                f'                     url="{REPO_DOWNLOAD_BASE}/{release_tag}/{jar_name}"\n'
                f'                     sha256="{sha256_hex}"\n'
                f'                     sha1="{sha1_hex}"/>\n'
                f'        </module>\n'
            )
        if additions:
            text = text.replace("    </modules>", "".join(additions) + "    </modules>", 1)

    text = update_announcement(text, version, release_tag, branch, commit, prerelease, len(discovered))

    updated = 0
    tag_re = re.compile(r"<([A-Za-z][A-Za-z0-9]*)\b([^>]*?)/>", re.DOTALL)

    def repl(match: re.Match[str]) -> str:
        nonlocal updated
        tag_name, attrs = match.group(1), match.group(2)
        url_m = re.search(r'url="([^"]+)"', attrs)
        if not url_m:
            return match.group(0)
        url = url_m.group(1)
        old_filename = url.rsplit("/", 1)[-1]
        target_filename = rewrite_release_filename(old_filename, version)
        lookup = target_filename if target_filename in hashes else old_filename
        if lookup not in hashes:
            return match.group(0)
        sha256_hex, sha1_hex = hashes[lookup]
        new_attrs = attrs
        if release_tag:
            new_url = re.sub(
                r'/releases/download/[^/]+/[^"]+$',
                lambda _: f"/releases/download/{release_tag}/{target_filename}",
                url,
            )
            new_attrs = new_attrs.replace(f'url="{url}"', f'url="{new_url}"', 1)
        if version:
            if tag_name in ("java", "bedrock"):
                new_attrs = re.sub(r'version="[^"]+"', lambda _: f'version="{version}"', new_attrs, count=1)
            elif tag_name == "clientMod":
                mc_m = re.search(r'mcVersion="([^"]+)"', new_attrs)
                if mc_m:
                    new_attrs = re.sub(
                        r'version="[^"]+"',
                        lambda _: f'version="{version}+{mc_m.group(1)}"',
                        new_attrs,
                        count=1,
                    )
        if 'sha256="' in new_attrs:
            new_attrs = re.sub(r'sha256="[^"]*"', lambda _: f'sha256="{sha256_hex}"', new_attrs)
        if 'sha1="' in new_attrs:
            new_attrs = re.sub(r'sha1="[^"]*"', lambda _: f'sha1="{sha1_hex}"', new_attrs)
        updated += 1
        return f"<{tag_name}{new_attrs}/>"

    text = tag_re.sub(repl, text)
    # Validate well-formed XML before writing
    ET.fromstring(text)
    manifest_path.write_text(text, encoding="utf-8")
    return updated


def update_modules_json(
    json_path: pathlib.Path,
    dist_dir: pathlib.Path,
    hashes: dict[str, tuple[str, str]],
    version: str,
    tag: str,
) -> int:
    data = json.loads(json_path.read_text(encoding="utf-8"))
    modules = data.get("modules", [])
    release_tag = normalize_tag(version, tag)
    existing_ids = {m.get("id") for m in modules}

    if release_tag:
        for mod_id in discover_game_module_jars(dist_dir):
            jar_name = f"{mod_id}.jar"
            if mod_id in existing_ids or jar_name not in hashes:
                continue
            _, mod_ver, _ = module_metadata(mod_id)
            modules.append({
                "id": mod_id,
                "version": mod_ver,
                "url": f"{REPO_DOWNLOAD_BASE}/{release_tag}/{jar_name}",
                "sha256": hashes[jar_name][0],
            })
            existing_ids.add(mod_id)

    updated = 0
    for mod in modules:
        url = mod.get("url", "")
        filename = url.rsplit("/", 1)[-1]
        if release_tag:
            mod["url"] = re.sub(
                r"/releases/download/[^/]+/",
                lambda _: f"/releases/download/{release_tag}/",
                url,
            )
        if filename in hashes:
            mod["sha256"] = hashes[filename][0]
            updated += 1

    data["modules"] = modules
    json_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    return updated


def parse_args(argv: list[str]) -> argparse.Namespace:
    # Preserve backwards-compatible positional invocation: update_manifest_hashes.py <repo_root> <version>
    if argv and not argv[0].startswith("-"):
        repo = argv[0]
        version = argv[1].lstrip("v") if len(argv) > 1 else ""
        return argparse.Namespace(
            repo=repo,
            version=version,
            tag=f"v{version}" if version else "",
            branch="",
            commit="",
            prerelease=("-" in version),
        )
    parser = argparse.ArgumentParser(description="Update GameCraft manifest.xml and modules/manifest.json checksums.")
    parser.add_argument("--repo", default=".", help="Path to repository root")
    parser.add_argument("--version", default="", help="Built GameCraft version (without leading v)")
    parser.add_argument("--tag", default="", help="GitHub Release tag (defaults to v<version>)")
    parser.add_argument("--branch", default="", help="Target branch whose manifest is being updated")
    parser.add_argument("--commit", default="", help="Short git commit ID")
    parser.add_argument("--prerelease", action="store_true", help="Mark manifest metadata as a pre-release")
    ns = parser.parse_args(argv)
    ns.version = ns.version.lstrip("v")
    return ns


def main(argv: list[str] | None = None) -> int:
    args = parse_args(sys.argv[1:] if argv is None else argv)
    repo_root = pathlib.Path(args.repo)
    dist_dir = repo_root / "build" / "distributions"
    if not dist_dir.is_dir():
        print(f"ERROR: Distribution directory not found: {dist_dir}", file=sys.stderr)
        return 1

    hashes = build_hash_map(dist_dir)
    xml_count = update_manifest_xml(
        repo_root / "manifest.xml",
        dist_dir,
        hashes,
        args.version,
        args.tag,
        args.branch,
        args.commit,
        args.prerelease,
    )
    json_count = update_modules_json(
        repo_root / "modules" / "manifest.json",
        dist_dir,
        hashes,
        args.version,
        args.tag,
    )
    print(
        f"Updated {xml_count} artifact entries in manifest.xml and {json_count} entries in modules/manifest.json "
        f"(version={args.version or 'unchanged'}, tag={normalize_tag(args.version, args.tag) or 'unchanged'}, "
        f"branch={args.branch or 'default'}, prerelease={args.prerelease})."
    )
    if xml_count < 20 or json_count < 9:
        print(
            f"ERROR: Suspiciously low manifest update count (xml={xml_count}, json={json_count}); "
            "check artifact filenames against manifest.xml.",
            file=sys.stderr,
        )
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
