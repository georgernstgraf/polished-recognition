#!/usr/bin/env python3
"""#285/#288 — drift check: every data-id in a mockup must exist as android:id.

The pseudo-HTML in docs/design/ui/ is the intent, the code is the truth.
A block that does not (or no longer) exist in the layout would be a dead
pointer — therefore this is an ERROR (exit 1). Conversely, a layout id without
a mockup is only a hint: not every view is a block the owner touches.

**Which files are checked (#288, #289):** the GALLERY SET, not the directory.
Read are the `<a href="….html">` targets in the `<nav class="tiles">` block of
`docs/design/ui/index.html` — that is the place where the design system
PUBLISHES its images. A new canonical mockup is entered there; a sketch is
not. This leaves unsolicited WIP files (#289) AND the owner sketches
(`workbench.html.sketch`, `workbench.css.sketch`, since 2026-12-13 — the sketch
`workbench-georg.html` was deleted on that day) unclaimed, without needing a
VCS filter: only `*.html` is checked anyway.

Two hard gates keep the set honest:
  1. if the block yields no file or one of them is missing → exit 2
     (loud failure instead of a silent empty set),
  2. every HTML file in the folder WITHOUT a gallery entry is reported
     ("N without gallery entry: …") — nothing disappears silently. The
     gallery file itself is excluded: it is the definition source of the
     set and not a mockup.

Stdlib only, so the pre-push hook runs without an environment.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LAYOUT_DIR = ROOT / "app" / "src" / "main" / "res" / "layout"
MOCKUP_DIR = ROOT / "docs" / "design" / "ui"
GALLERY = MOCKUP_DIR / "index.html"

LAYOUT_ID = re.compile(r'android:id="@\+id/([A-Za-z0-9_]+)"')
DATA_ID = re.compile(r'data-id="([^"]+)"')

# The gallery tiles: `<nav class="tiles"> … </nav>` with one
# `<a href="name.html">` per mockup.
TILES_BLOCK = re.compile(
    r'<nav class="tiles">(.*?)</nav>', re.DOTALL | re.IGNORECASE
)
TILE_LINK = re.compile(r'<a\s[^>]*href="([^"]+\.html)"', re.IGNORECASE)


def layout_ids() -> set[str]:
    ids: set[str] = set()
    for path in sorted(LAYOUT_DIR.glob("*.xml")):
        ids.update(LAYOUT_ID.findall(path.read_text(encoding="utf-8")))
    return ids


def gallery_pages() -> list[Path] | None:
    """The published mockups, in gallery order.

    `None` means: the gallery itself is missing or carries no tile block —
    then the set cannot be determined and the check fails loudly.
    """
    if not GALLERY.is_file():
        return None
    text = GALLERY.read_text(encoding="utf-8")
    block = TILES_BLOCK.search(text)
    if block is None:
        return None
    return [MOCKUP_DIR / name for name in TILE_LINK.findall(block.group(1))]


def mockup_refs(pages: list[Path]) -> dict[str, list[str]]:
    """data-id -> files in which it appears (an id may occur more than once)."""
    refs: dict[str, list[str]] = {}
    for path in pages:
        for name in DATA_ID.findall(path.read_text(encoding="utf-8")):
            refs.setdefault(name, []).append(path.name)
    return refs


def sketches(pages: list[Path]) -> list[str]:
    """HTML files in the folder that are NOT in the gallery (sketches)."""
    published = {path.name for path in pages}
    return sorted(
        path.name
        for path in MOCKUP_DIR.glob("*.html")
        if path.name not in published and path.name != GALLERY.name
    )


def main(argv: list[str]) -> int:
    verbose = "-v" in argv or "--verbose" in argv
    if not LAYOUT_DIR.is_dir() or not MOCKUP_DIR.is_dir():
        print(
            f"ui-mockup: missing {LAYOUT_DIR} or {MOCKUP_DIR}",
            file=sys.stderr,
        )
        return 2
    pages = gallery_pages()
    if not pages:
        print(
            f"ui-mockup: {GALLERY} names no mockup in <nav class=\"tiles\"> — "
            "the check set cannot be determined",
            file=sys.stderr,
        )
        return 2
    missing = [path.name for path in pages if not path.is_file()]
    if missing:
        print(
            "ui-mockup: the gallery links missing files: " + ", ".join(missing),
            file=sys.stderr,
        )
        return 2

    known = layout_ids()
    refs = mockup_refs(pages)
    unknown = sorted(name for name in refs if name not in known)
    unused = sorted(known - refs.keys())
    print(
        f"ui-mockup: {len(refs)} data-ids in {len(pages)} files, "
        f"{len(known)} layout ids — "
        f"{len(unknown)} errors, {len(unused)} without mockup"
    )
    drawn = sketches(pages)
    if drawn:
        print(f"{len(drawn)} without gallery entry: {', '.join(drawn)}")
    if unknown:
        print(
            "\nERRORS — these data-ids are in no layout:",
            file=sys.stderr,
        )
        for name in unknown:
            where = ", ".join(sorted(set(refs[name])))
            print(f"  {name}  ({where})", file=sys.stderr)
        return 1
    if verbose:
        for name in unused:
            print(f"  without mockup: {name}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
