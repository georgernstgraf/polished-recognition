#!/usr/bin/env python3
"""#301 — static doc check for README, website and manual.

Checks without an emulator and without a network:
  1. every relative `src`/`href`/`srcset` in `README.md` and `docs/index.html`
     resolves (a Jekyll route such as `privacy-policy` may point to
     `docs/privacy-policy.html`; anchors, external URLs and macros are
     ignored),
  2. every referenced `docs/img/...` path exists,
  3. `docs/help.html` is reachable from README or site navigation; if the
     README points to `docs/help.html`, `fixUrls()` in `docs/index.html` must
     rewrite the link to the site route `help.html`,
  4. no verbatim text block copied from `docs/help.html` (>= 200 characters)
     appears in the README,
  5. `docs/help.html` stays offline-capable: no `<script src>`, no
     `<link rel="stylesheet">` and no external CSS URL (`@import`/`url()`),
  6. a screenshot manifest in `docs/img/` (if present) is complete
     (all 15 required states, Help optional) and matches the flat
     `<name>-light.png`/`<name>-dark.png` files.

Stdlib only, so the pre-push hook runs without an environment.
Exit codes as in `check-ui-mockup.py`: 0 green, 1 finding, 2 check set missing/broken.
"""

from __future__ import annotations

import html
import json
import re
import sys
import urllib.parse
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
README = ROOT / "README.md"
DOCS = ROOT / "docs"
INDEX = DOCS / "index.html"
HELP = DOCS / "help.html"
IMG_DIR = DOCS / "img"
MANIFEST = IMG_DIR / "manifest.json"

HELP_DUPLICATE_LIMIT = 200

ATTR_RE = re.compile(
    r'\b(src|href|srcset)\s*=\s*(?:"([^"]*)"|\'([^\']*)\')', re.IGNORECASE
)
MD_LINK_RE = re.compile(r"\]\(\s*<?([^)\s>]+)>?")
MD_REF_DEF_RE = re.compile(
    r"^[ \t]{0,3}\[[^\]\n]+\]:[ \t]*(?:<([^>\n]+)>|(\S+))", re.MULTILINE
)
DOCS_IMG_RE = re.compile(r"docs/img/[A-Za-z0-9._\-/]+")
SCHEME_RE = re.compile(r"^[A-Za-z][A-Za-z0-9+.-]*:")
SCRIPT_STYLE_RE = re.compile(
    r"<(script|style)\b[^>]*>.*?</\1>", re.DOTALL | re.IGNORECASE
)
STYLE_BLOCK_RE = re.compile(
    r"<style\b[^>]*>(.*?)</style\s*>", re.DOTALL | re.IGNORECASE
)
STYLE_ATTR_RE = re.compile(
    r"\bstyle\s*=\s*(?:\"([^\"]*)\"|'([^']*)')", re.IGNORECASE
)
CSS_URL_RE = re.compile(
    r"url\(\s*(?:\"([^\"]*)\"|'([^']*)'|([^)]*?))\s*\)"
    r"|@import\s+(?:\"([^\"]*)\"|'([^']*)')",
    re.IGNORECASE,
)
EXTERNAL_CSS_URL_RE = re.compile(r"^(?:https?:)?//", re.IGNORECASE)
TAG_RE = re.compile(r"<[^>]+>")
MD_IMAGE_LINK_RE = re.compile(r"!?\[([^\]]*)\]\([^)]*\)")
FIXURLS_RE = re.compile(
    r"function\s+fixUrls\s*\(root\)\s*\{(.*?)\n\}", re.DOTALL
)
SCREENSHOT_NAME_RE = re.compile(r"-(light|dark)\.png$")
REQUIRED_SCREENSHOT_STATES = (
    "ime-idle",
    "ime-recording",
    "ime-paused",
    "ime-processing",
    "workbench-empty",
    "workbench-stored",
    "workbench-raw-open",
    "workbench-polished-open",
    "workbench-leftover",
    "settings",
    "settings-providers",
    "settings-prompts",
    "settings-output",
    "settings-advanced",
    "settings-advanced-config",
)
OPTIONAL_SCREENSHOT_STATES = ("help",)


def _attr_links(text: str) -> list[str]:
    urls: list[str] = []
    for match in ATTR_RE.finditer(text):
        value = html.unescape(match.group(2) if match.group(2) is not None else match.group(3))
        attr = match.group(1).lower()
        if attr == "srcset":
            for candidate in value.split(","):
                url = candidate.strip().split()[0] if candidate.strip() else ""
                if url:
                    urls.append(url)
        elif value:
            urls.append(value)
    return urls


def html_links(text: str) -> list[str]:
    """Relative/absolute links and images from real HTML (without scripts/styles)."""
    return _attr_links(SCRIPT_STYLE_RE.sub("", text))


def markdown_links(text: str) -> list[str]:
    """Link/image targets from Markdown (inline and reference form) plus HTML."""
    links = list(MD_LINK_RE.findall(text))
    for match in MD_REF_DEF_RE.finditer(text):
        target = match.group(1) or match.group(2)
        if target:
            links.append(target.strip())
    links.extend(_attr_links(text))
    return links


def is_ignored_link(url: str) -> bool:
    value = html.unescape(url).strip()
    if not value or value.startswith("#") or value.startswith("//"):
        return True
    if SCHEME_RE.match(value):
        return True
    if "{{" in value or "}}" in value or "${" in value:
        return True
    return False


def link_target(url: str, base_dir: Path) -> Path | None:
    """Existing target of a relative link, otherwise None."""
    value = html.unescape(url).strip()
    clean = urllib.parse.unquote(value.split("#", 1)[0].split("?", 1)[0])
    if not clean:
        return None
    target = (base_dir / clean).resolve()
    if target.exists():
        return target
    # Jekyll serviert `privacy-policy.html` als Route `privacy-policy`.
    if base_dir == DOCS.resolve() and not Path(clean).suffix:
        candidate = (base_dir / (clean + ".html")).resolve()
        if candidate.is_file():
            return candidate
    return None


def relative_refs(text: str, link_extractor, base_dir: Path) -> tuple[list[tuple[str, Path | None]], list[str]]:
    checked: list[tuple[str, Path | None]] = []
    unresolved: list[str] = []
    for url in link_extractor(text):
        if is_ignored_link(url):
            continue
        target = link_target(url, base_dir)
        checked.append((url, target))
        if target is None:
            unresolved.append(url)
    return checked, unresolved


def docs_img_paths(text: str) -> list[str]:
    return sorted(set(DOCS_IMG_RE.findall(text)))


def missing_docs_img_paths(text: str) -> list[str]:
    missing: list[str] = []
    for ref in docs_img_paths(text):
        if not (ROOT / ref).exists():
            missing.append(ref)
    return missing


def help_reachable(readme_text: str, index_text: str) -> tuple[bool, bool]:
    """(linked from README, linked from site navigation)."""
    readme_targets = [
        link_target(url, ROOT)
        for url in markdown_links(readme_text)
        if not is_ignored_link(url)
    ]
    from_readme = any(
        target is not None and target == HELP.resolve() for target in readme_targets
    )

    nav = re.search(r"<nav\b.*?</nav>", SCRIPT_STYLE_RE.sub("", index_text), re.DOTALL | re.IGNORECASE)
    nav_html = nav.group(0) if nav else ""
    nav_targets = [
        link_target(url, DOCS)
        for url in html_links(nav_html)
        if not is_ignored_link(url)
    ]
    from_site = any(
        target is not None and target == HELP.resolve() for target in nav_targets
    )
    return from_readme, from_site


def fixurls_maps_help(index_text: str) -> bool:
    match = FIXURLS_RE.search(index_text)
    if match is None:
        return False
    body = match.group(1)
    return "docs/help.html" in body and "help.html" in body


def _visible_text(source: str, *, markdown: bool) -> str:
    text = SCRIPT_STYLE_RE.sub(" ", source)
    if markdown:
        text = MD_IMAGE_LINK_RE.sub(lambda m: m.group(1), text)
    text = TAG_RE.sub(" ", text)
    text = html.unescape(text)
    text = re.sub(r"[`*_]+", "", text)
    text = re.sub(r"\s+", " ", text).strip().casefold()
    return text


def duplicated_help_block(readme_text: str, help_text: str, limit: int = HELP_DUPLICATE_LIMIT) -> str | None:
    """First >=`limit`-character block from help.html that appears verbatim in the README."""
    readme_norm = _visible_text(readme_text, markdown=True)
    help_norm = _visible_text(help_text, markdown=False)
    if len(readme_norm) < limit or len(help_norm) < limit:
        return None
    for start in range(0, len(readme_norm) - limit + 1):
        window = readme_norm[start : start + limit]
        if window in help_norm:
            return window
    return None


def _external_css_urls(css: str) -> list[str]:
    urls: list[str] = []
    for match in CSS_URL_RE.finditer(css):
        url = next((group for group in match.groups() if group is not None), "").strip()
        if url and EXTERNAL_CSS_URL_RE.match(url) and url not in urls:
            urls.append(url)
    return urls


def offline_problems(help_text: str) -> list[str]:
    problems: list[str] = []
    for match in re.finditer(r"<script\b[^>]*>", help_text, re.IGNORECASE):
        if re.search(r"\bsrc\s*=", match.group(0), re.IGNORECASE):
            problems.append("help.html: <script src> found (must be inline)")
            break
    for match in re.finditer(r"<link\b[^>]*>", help_text, re.IGNORECASE):
        tag = match.group(0)
        if re.search(r"\brel\s*=\s*[\"']?[^\"'>]*stylesheet", tag, re.IGNORECASE):
            problems.append("help.html: <link rel=stylesheet> found (must be inline)")
            break
    external_css: list[str] = []
    css_sources = list(STYLE_BLOCK_RE.findall(help_text))
    css_sources.extend(
        match.group(1) if match.group(1) is not None else match.group(2)
        for match in STYLE_ATTR_RE.finditer(help_text)
    )
    for css in css_sources:
        for url in _external_css_urls(css):
            if url not in external_css:
                external_css.append(url)
    for url in external_css:
        problems.append(
            f"help.html: external CSS URL found (must work offline): {url}"
        )
    return problems


def _manifest_path() -> Path | None:
    if MANIFEST.is_file():
        return MANIFEST
    if IMG_DIR.is_dir():
        for candidate in sorted(IMG_DIR.glob("*manifest*.json")):
            if candidate.is_file():
                return candidate
    return None


def _manifest_entries(data: object) -> list[object] | None:
    if isinstance(data, list):
        return data
    if isinstance(data, dict):
        for key in ("screenshots", "entries", "items", "shots", "images", "files"):
            value = data.get(key)
            if isinstance(value, list):
                return value
    return None


def _field(entry: dict, aliases: tuple[str, ...]) -> object:
    for name in aliases:
        if name in entry and entry[name] not in (None, ""):
            return entry[name]
    return None


def manifest_check() -> tuple[str, list[str], int, str]:
    """(status, errors, entries, display). status: absent|ok|error|invalid."""
    path = _manifest_path()
    if path is None:
        return "absent", [], 0, "manifest missing (skipped)"
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        return "invalid", [f"{path.name}: manifest unreadable: {exc}"], 0, path.name
    entries = _manifest_entries(data)
    if entries is None:
        return (
            "invalid",
            [f"{path.name}: manifest needs a list of entries"],
            0,
            path.name,
        )
    errors: list[str] = []
    if not entries:
        errors.append(f"{path.name}: manifest contains no entries")
    listed: set[str] = set()
    modes_by_state: dict[str, set[str]] = {}

    for number, entry in enumerate(entries, start=1):
        where = f"{path.name}[{number}]"
        if not isinstance(entry, dict):
            errors.append(f"{where}: entry is not an object")
            continue
        state = _field(entry, ("state",))
        mode = _field(entry, ("mode", "theme"))
        file_name = _field(entry, ("file", "filename", "path"))
        source = _field(entry, ("source", "capture"))
        missing = [
            name
            for name, value in (
                ("state", state),
                ("mode", mode),
                ("file", file_name),
                ("source", source),
            )
            if not isinstance(value, str) or not value.strip()
        ]
        if missing:
            errors.append(f"{where}: required fields missing: {', '.join(missing)}")
            continue
        mode_norm = mode.strip().lower()
        if mode_norm not in ("light", "dark"):
            errors.append(f"{where}: mode is '{mode}', expected light|dark")
            continue
        file_name = file_name.strip()
        if "/" in file_name or "\\" in file_name or ".." in Path(file_name).parts:
            errors.append(
                f"{where}: {file_name} is not flat directly in docs/img/ (#298)"
            )
            continue
        if not SCREENSHOT_NAME_RE.search(file_name):
            errors.append(
                f"{where}: {file_name} does not follow <name>-light.png/<name>-dark.png"
            )
        if not file_name.endswith(f"-{mode_norm}.png"):
            errors.append(f"{where}: mode '{mode_norm}' does not match {file_name}")
        if file_name in listed:
            errors.append(f"{where}: {file_name} duplicate in manifest")
        listed.add(file_name)
        if not (IMG_DIR / file_name).is_file():
            errors.append(f"{where}: file missing: docs/img/{file_name}")
        modes_by_state.setdefault(state.strip(), set()).add(mode_norm)

    for state in REQUIRED_SCREENSHOT_STATES:
        if state not in modes_by_state:
            errors.append(f"{path.name}: required state '{state}' missing in manifest")
    for state in sorted(modes_by_state):
        if (
            state not in REQUIRED_SCREENSHOT_STATES
            and state not in OPTIONAL_SCREENSHOT_STATES
        ):
            errors.append(f"{path.name}: unknown state '{state}' in manifest")
    for state, modes in sorted(modes_by_state.items()):
        for required in ("light", "dark"):
            if required not in modes:
                errors.append(f"{path.name}: state '{state}' has no {required} image")

    if IMG_DIR.is_dir():
        actual = sorted(
            item.name
            for item in IMG_DIR.iterdir()
            if item.is_file() and SCREENSHOT_NAME_RE.search(item.name)
        )
        for name in actual:
            if name not in listed:
                errors.append(
                    f"{path.name}: docs/img/{name} missing from manifest"
                )
    status = "ok" if not errors else "error"
    return status, errors, len(entries), f"{path.name} ({len(entries)} entries)"


def main(argv: list[str]) -> int:
    if "--help" in argv or "-h" in argv:
        print(
            "usage: check-docs.py [--verbose] [--help]\n"
            "Checks README/site links, Help reachability, Help text duplicates,\n"
            "offline-capable help.html and the screenshot manifest in docs/img/."
        )
        return 0
    unknown = [arg for arg in argv if arg not in ("-v", "--verbose")]
    if unknown:
        print(f"docs: unknown option: {', '.join(unknown)}", file=sys.stderr)
        return 2
    verbose = "-v" in argv or "--verbose" in argv

    missing_inputs = [
        str(path)
        for path in (README, INDEX, HELP)
        if not path.is_file()
    ]
    if missing_inputs:
        print(
            "docs: missing " + ", ".join(missing_inputs),
            file=sys.stderr,
        )
        return 2

    readme_text = README.read_text(encoding="utf-8")
    index_text = INDEX.read_text(encoding="utf-8")
    help_text = HELP.read_text(encoding="utf-8")

    errors: list[str] = []

    readme_checked, readme_unresolved = relative_refs(
        readme_text, markdown_links, ROOT
    )
    index_checked, index_unresolved = relative_refs(index_text, html_links, DOCS)
    for label, urls in (
        ("README.md", readme_unresolved),
        ("docs/index.html", index_unresolved),
    ):
        for url in urls:
            errors.append(f"{label}: relative link does not resolve: {url}")

    for label, text in (
        ("README.md", readme_text),
        ("docs/index.html", SCRIPT_STYLE_RE.sub("", index_text)),
    ):
        for ref in missing_docs_img_paths(text):
            errors.append(f"{label}: image path missing: {ref}")

    from_readme, from_site = help_reachable(readme_text, index_text)
    if not (from_readme or from_site):
        errors.append(
            "docs/help.html is linked neither from README.md nor from the site navigation"
        )
    if from_readme and not fixurls_maps_help(index_text):
        errors.append(
            "docs/index.html: fixUrls() does not map docs/help.html to help.html"
        )
    duplicate = duplicated_help_block(readme_text, help_text)
    if duplicate is not None:
        errors.append(
            "README.md: copied help text block (>= "
            f"{HELP_DUPLICATE_LIMIT} characters): \"{duplicate[:60]}…\""
        )

    errors.extend(offline_problems(help_text))

    manifest_status, manifest_errors, _, manifest_label = manifest_check()
    if manifest_status == "invalid":
        errors.extend(manifest_errors)
        print(
            f"docs: {len(readme_checked)} links in README.md, "
            f"{len(index_checked)} in docs/index.html — "
            f"manifest unusable: {manifest_label}",
            file=sys.stderr,
        )
        for error in errors:
            print(f"  {error}", file=sys.stderr)
        return 2
    errors.extend(manifest_errors)

    if verbose:
        for label, checked in (
            ("README.md", readme_checked),
            ("docs/index.html", index_checked),
        ):
            for url, target in checked:
                print(f"  {label}: {url} -> {target}")
        print(
            f"  manifest: {manifest_label}, status={manifest_status}"
        )

    help_state = (
        "README+Site" if from_readme and from_site
        else "README" if from_readme
        else "Site" if from_site
        else "MISSING"
    )
    print(
        f"docs: {len(readme_checked)} links in README.md, "
        f"{len(index_checked)} in docs/index.html, Help: {help_state}, "
        f"Manifest: {manifest_label} — {len(errors)} errors"
    )
    if errors:
        print("\nERRORS — doc check:", file=sys.stderr)
        for error in errors:
            print(f"  {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
