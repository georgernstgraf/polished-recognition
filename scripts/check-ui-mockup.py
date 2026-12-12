#!/usr/bin/env python3
"""#285 — Drift-Prüfung: jedes data-id im Abbild muss als android:id existieren.

Das Pseudo-HTML in docs/design/ui/ ist die Absicht, der Code ist die Wahrheit.
Ein Block, den es im Layout nicht (mehr) gibt, wäre ein toter Zeigestock —
deshalb ist das ein FEHLER (Exit 1). Umgekehrt ist ein Layout-Id ohne Abbild
nur ein Hinweis: nicht jede View ist ein Block, den der Owner anfasst.

Nur stdlib, damit der pre-push-Hook ohne Umgebung läuft.
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LAYOUT_DIR = ROOT / "app" / "src" / "main" / "res" / "layout"
MOCKUP_DIR = ROOT / "docs" / "design" / "ui"

LAYOUT_ID = re.compile(r'android:id="@\+id/([A-Za-z0-9_]+)"')
DATA_ID = re.compile(r'data-id="([^"]+)"')


def layout_ids() -> set[str]:
    ids: set[str] = set()
    for path in sorted(LAYOUT_DIR.glob("*.xml")):
        ids.update(LAYOUT_ID.findall(path.read_text(encoding="utf-8")))
    return ids


def mockup_refs() -> dict[str, list[str]]:
    """data-id -> Dateien, in denen es steht (ein Id darf mehrfach vorkommen)."""
    refs: dict[str, list[str]] = {}
    for path in sorted(MOCKUP_DIR.glob("*.html")):
        for name in DATA_ID.findall(path.read_text(encoding="utf-8")):
            refs.setdefault(name, []).append(path.name)
    return refs


def main(argv: list[str]) -> int:
    verbose = "-v" in argv or "--verbose" in argv
    if not LAYOUT_DIR.is_dir() or not MOCKUP_DIR.is_dir():
        print(
            f"ui-mockup: fehlt {LAYOUT_DIR} oder {MOCKUP_DIR}",
            file=sys.stderr,
        )
        return 2
    known = layout_ids()
    refs = mockup_refs()
    unknown = sorted(name for name in refs if name not in known)
    unused = sorted(known - refs.keys())
    files = len(list(MOCKUP_DIR.glob("*.html")))
    print(
        f"ui-mockup: {len(refs)} data-ids in {files} Dateien, "
        f"{len(known)} Layout-Ids — "
        f"{len(unknown)} Fehler, {len(unused)} ohne Abbild"
    )
    if unknown:
        print(
            "\nFEHLER — diese data-ids stehen in keinem Layout:",
            file=sys.stderr,
        )
        for name in unknown:
            where = ", ".join(sorted(set(refs[name])))
            print(f"  {name}  ({where})", file=sys.stderr)
        return 1
    if verbose:
        for name in unused:
            print(f"  ohne Abbild: {name}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
