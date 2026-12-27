#!/usr/bin/env python3
"""#289/#288 — tests for `scripts/check-ui-mockup.py`.

Since #288 the check reads the GALLERY SET (`<nav class="tiles">` in
`docs/design/ui/index.html`) instead of `Path.glob('*.html')`. #289 documented
the defect in the old behaviour (unsolicited files turned the gate red) and
required a test case; these are the four cases that carry the convention:

  * an extra file WITHOUT a gallery entry ⇒ exit 0, and the sketch line
    names it (nothing disappears silently),
  * a gallery link to a missing file ⇒ exit 2 (loud failure),
  * an unknown `data-id` in a PUBLISHED image ⇒ exit 1,
  * an empty tile block ⇒ exit 2.

Plus a run against the real tree: green, and the two owner sketches appear by
name in the sketch line.

Stdlib only; callable as `python3 scripts/check_ui_mockup_test.py` (the
pre-push hook does that) or via `unittest discover -s scripts`.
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
        self.assertIn("1 without gallery entry: sketch.html", out)

    def test_the_gallery_file_itself_is_never_reported_as_a_sketch(self) -> None:
        code, out, _ = self.run_check()

        self.assertEqual(code, 0)
        self.assertNotIn("without gallery entry", out)

    def test_a_gallery_link_to_a_missing_file_fails_loudly(self) -> None:
        (self.mockup_dir / "one.html").unlink()

        code, _, err = self.run_check()

        self.assertEqual(code, 2)
        self.assertIn("missing files", err)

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
        self.assertIn("cannot be determined", err)

    def test_the_real_tree_is_green_and_claims_no_sketches(self) -> None:
        checker = load_checker()
        checker.LAYOUT_DIR = REPO / "app" / "src" / "main" / "res" / "layout"
        checker.MOCKUP_DIR = REPO / "docs" / "design" / "ui"
        checker.GALLERY = checker.MOCKUP_DIR / "index.html"
        out, err = io.StringIO(), io.StringIO()

        with redirect_stdout(out), redirect_stderr(err):
            code = checker.main([])

        self.assertEqual(code, 0, err.getvalue())
        # The owner sketches carry .sketch (workbench.html.sketch,
        # workbench.css.sketch): nothing in the folder stays outside the gallery.
        self.assertNotIn("without gallery entry", out.getvalue())


if __name__ == "__main__":
    sys.exit(unittest.main())
