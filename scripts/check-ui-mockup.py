#!/usr/bin/env python3
"""#285/#288 — Drift-Prüfung: jedes data-id im Abbild muss als android:id existieren.

Das Pseudo-HTML in docs/design/ui/ ist die Absicht, der Code ist die Wahrheit.
Ein Block, den es im Layout nicht (mehr) gibt, wäre ein toter Zeigestock —
deshalb ist das ein FEHLER (Exit 1). Umgekehrt ist ein Layout-Id ohne Abbild
nur ein Hinweis: nicht jede View ist ein Block, den der Owner anfasst.

**Welche Dateien geprüft werden (#288, #289):** die MENGE DER GALERIE, nicht
das Verzeichnis. Gelesen werden die `<a href="….html">`-Ziele im Block
`<nav class="tiles">` von `docs/design/ui/index.html` — das ist die Stelle, an
der das Design-System seine Bilder VERÖFFENTLICHT. Ein neues kanonisches
Abbild wird dort eingetragen; eine Skizze nicht. Damit bleiben unaufgeforderte
WIP-Dateien (#289) UND die Owner-Skizzen
(`workbench.html.sketch`, `workbench.css.sketch`, seit 2026-12-13 — die Skizze
`workbench-georg.html` ist an dem Tag gelöscht) unbeansprucht, ohne dass ein
VCS-Filter nötig wäre: geprüft wird ohnehin nur `*.html`.

Zwei harte Gates halten die Menge ehrlich:
  1. liefert der Block keine Datei oder fehlt eine daraus → Exit 2
     (lauter Fehlschlag statt stiller Leermenge),
  2. jede HTML-Datei im Ordner OHNE Galerie-Eintrag wird gemeldet
     („N ohne Galerie-Eintrag: …") — nichts verschwindet still. Die
     Galerie-Datei selbst ist ausgenommen: sie ist die Definitionsquelle der
     Menge und kein Abbild.

Nur stdlib, damit der pre-push-Hook ohne Umgebung läuft.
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

# Die Kacheln der Galerie: `<nav class="tiles"> … </nav>` mit einem
# `<a href="name.html">` je Abbild.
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
    """Die veröffentlichten Abbilder, in Galerie-Reihenfolge.

    `None` heißt: die Galerie selbst fehlt oder trägt keinen Kachel-Block —
    dann ist die Menge nicht bestimmbar und der Check schlägt laut fehl.
    """
    if not GALLERY.is_file():
        return None
    text = GALLERY.read_text(encoding="utf-8")
    block = TILES_BLOCK.search(text)
    if block is None:
        return None
    return [MOCKUP_DIR / name for name in TILE_LINK.findall(block.group(1))]


def mockup_refs(pages: list[Path]) -> dict[str, list[str]]:
    """data-id -> Dateien, in denen es steht (ein Id darf mehrfach vorkommen)."""
    refs: dict[str, list[str]] = {}
    for path in pages:
        for name in DATA_ID.findall(path.read_text(encoding="utf-8")):
            refs.setdefault(name, []).append(path.name)
    return refs


def sketches(pages: list[Path]) -> list[str]:
    """HTML-Dateien im Ordner, die NICHT in der Galerie stehen (Skizzen)."""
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
            f"ui-mockup: fehlt {LAYOUT_DIR} oder {MOCKUP_DIR}",
            file=sys.stderr,
        )
        return 2
    pages = gallery_pages()
    if not pages:
        print(
            f"ui-mockup: {GALLERY} nennt kein Abbild in <nav class=\"tiles\"> — "
            "die Prüfmenge ist nicht bestimmbar",
            file=sys.stderr,
        )
        return 2
    missing = [path.name for path in pages if not path.is_file()]
    if missing:
        print(
            "ui-mockup: die Galerie verlinkt fehlende Dateien: " + ", ".join(missing),
            file=sys.stderr,
        )
        return 2

    known = layout_ids()
    refs = mockup_refs(pages)
    unknown = sorted(name for name in refs if name not in known)
    unused = sorted(known - refs.keys())
    print(
        f"ui-mockup: {len(refs)} data-ids in {len(pages)} Dateien, "
        f"{len(known)} Layout-Ids — "
        f"{len(unknown)} Fehler, {len(unused)} ohne Abbild"
    )
    drawn = sketches(pages)
    if drawn:
        print(f"{len(drawn)} ohne Galerie-Eintrag: {', '.join(drawn)}")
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
