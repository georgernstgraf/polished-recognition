#!/usr/bin/env python3
"""#289/#288 — Tests für `scripts/check-ui-mockup.py`.

Der Check liest seit #288 die MENGE DER GALERIE (`<nav class="tiles">` in
`docs/design/ui/index.html`) statt `Path.glob('*.html')`. #289 hat den Defekt
am alten Verhalten belegt (unaufgeforderte Dateien machten den Gate rot) und
einen Testfall verlangt; das sind die vier Fälle, die die Konvention tragen:

  * eine zusätzliche Datei OHNE Galerie-Eintrag ⇒ Exit 0, und die Skizzen-Zeile
    nennt sie (nichts verschwindet still),
  * ein Galerie-Link auf eine fehlende Datei ⇒ Exit 2 (lauter Fehlschlag),
  * ein unbekanntes `data-id` in einem VERÖFFENTLICHTEN Bild ⇒ Exit 1,
  * ein leerer Kachel-Block ⇒ Exit 2.

Dazu ein Lauf gegen den echten Baum: grün, und die zwei Owner-Skizzen stehen
namentlich in der Skizzen-Zeile.

Nur stdlib; aufrufbar als `python3 scripts/check_ui_mockup_test.py` (der
pre-push-Hook tut das) oder über `unittest discover -s scripts`.
"""

from __future__ import annotations

import importlib.util
import io
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SCRIPT = Path(__file__).with_name("check-ui-mockup.py")
REPO = Path(__file__).resolve().parent.parent


def load_checker():
    spec = importlib.util.spec_from_file_location("check_ui_mockup", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


GALLERY_HTML = """<!doctype html>
<html><body>
<nav class="tiles">
  <a href="one.html"><h2>One</h2></a>
</nav>
</body></html>
"""

LAYOUT_XML = """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android">
    <View android:id="@+id/one_block" />
</LinearLayout>
"""


class CheckUiMockupTest(unittest.TestCase):

    def setUp(self) -> None:
        self.checker = load_checker()
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        self.layout_dir = root / "layout"
        self.mockup_dir = root / "ui"
        self.layout_dir.mkdir()
        self.mockup_dir.mkdir()
        (self.layout_dir / "screen.xml").write_text(LAYOUT_XML, encoding="utf-8")
        (self.mockup_dir / "index.html").write_text(GALLERY_HTML, encoding="utf-8")
        (self.mockup_dir / "one.html").write_text(
            '<screen><bar data-id="one_block"></bar></screen>', encoding="utf-8"
        )
        self.checker.LAYOUT_DIR = self.layout_dir
        self.checker.MOCKUP_DIR = self.mockup_dir
        self.checker.GALLERY = self.mockup_dir / "index.html"

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def run_check(self) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = self.checker.main([])
        return code, out.getvalue(), err.getvalue()

    def test_a_file_outside_the_gallery_is_a_sketch_and_never_fails_the_gate(self) -> None:
        (self.mockup_dir / "sketch.html").write_text(
            '<screen><bar data-id="not_a_layout_id"></bar></screen>', encoding="utf-8"
        )

        code, out, _ = self.run_check()

        self.assertEqual(code, 0, "an unpublished file must not turn the gate red (#289)")
        self.assertIn("1 ohne Galerie-Eintrag: sketch.html", out)

    def test_the_gallery_file_itself_is_never_reported_as_a_sketch(self) -> None:
        code, out, _ = self.run_check()

        self.assertEqual(code, 0)
        self.assertNotIn("ohne Galerie-Eintrag", out)

    def test_a_gallery_link_to_a_missing_file_fails_loudly(self) -> None:
        (self.mockup_dir / "one.html").unlink()

        code, _, err = self.run_check()

        self.assertEqual(code, 2)
        self.assertIn("fehlende Dateien", err)

    def test_an_unknown_data_id_in_a_published_page_is_an_error(self) -> None:
        (self.mockup_dir / "one.html").write_text(
            '<screen><bar data-id="not_a_layout_id"></bar></screen>', encoding="utf-8"
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("not_a_layout_id", err)

    def test_a_gallery_without_tiles_fails_loudly(self) -> None:
        (self.mockup_dir / "index.html").write_text("<html></html>", encoding="utf-8")

        code, _, err = self.run_check()

        self.assertEqual(code, 2)
        self.assertIn("nicht bestimmbar", err)

    def test_the_real_tree_is_green_and_claims_no_sketches(self) -> None:
        checker = load_checker()
        checker.LAYOUT_DIR = REPO / "app" / "src" / "main" / "res" / "layout"
        checker.MOCKUP_DIR = REPO / "docs" / "design" / "ui"
        checker.GALLERY = checker.MOCKUP_DIR / "index.html"
        out, err = io.StringIO(), io.StringIO()

        with redirect_stdout(out), redirect_stderr(err):
            code = checker.main([])

        self.assertEqual(code, 0, err.getvalue())
        # Die Owner-Skizzen tragen .sketch (workbench.html.sketch,
        # workbench.css.sketch): nichts im Ordner bleibt außerhalb der Galerie.
        self.assertNotIn("ohne Galerie-Eintrag", out.getvalue())


if __name__ == "__main__":
    sys.exit(unittest.main())
