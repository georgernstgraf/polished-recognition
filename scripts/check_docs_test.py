#!/usr/bin/env python3
"""#301 — Tests für `scripts/check-docs.py`.

Die Fälle tragen die Doku-Gates:
  * relative Links/Bilder in README und Site müssen auflösen (Site-Routen,
    Anker, externe URLs und Makros sind erlaubt),
  * `docs/help.html` muss von README oder Site-Navigation erreichbar sein,
    und ein README-Link auf `docs/help.html` braucht die `fixUrls()`-Abbildung,
  * kopierte Help-Blöcke ab 200 Zeichen im README sind ein Fehler, kurze
    Zitate nicht,
  * `help.html` darf keine externen Skripte/Stylesheets/CSS-URLs laden,
  * Markdown-Referenzlinks (`[text][ref]` + `[ref]: path`) werden geprüft,
  * ein Screenshot-Manifest unter `docs/img/` wird nur geprüft, wenn es da ist
    (dann vollständig mit allen 15 Pflichtzuständen, Help optional, flach und
    passend zu den Dateien),
  * der echte Baum ist grün.

Nur stdlib; aufrufbar als `python3 scripts/check_docs_test.py` (der
pre-push-Hook tut das) oder über `unittest discover -s scripts`.
"""

from __future__ import annotations

import importlib.util
import io
import json
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

SCRIPT = Path(__file__).with_name("check-docs.py")
REPO = Path(__file__).resolve().parent.parent

REQUIRED_STATES = (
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

LONG_HELP = (
    "Polished Recognition turns your voice into polished text with your own "
    "speech and language providers. Tap the microphone, speak naturally, and "
    "the take is transcribed and refined before it lands in the field you are "
    "typing in. Pause and resume whenever you need; the recording buffer keeps "
    "everything until you send or discard it."
)

READ_ME = """# Demo

<img src="docs/img/one.png" alt="One">

See the [Installation Guide](INSTALLATION.md) and the [Help](docs/help.html).

## Help

The user manual is [docs/help.html](docs/help.html).
"""

INDEX_HTML = """<!doctype html>
<html><body>
<nav class="mainnav">
  <a href="#" data-page="README.md">About</a>
  <a href="help.html">Help</a>
  <a href="privacy-policy">Privacy</a>
</nav>
<main>
  <img src="img/one.png" alt="One">
  <a href="#top">Top</a>
  <a href="https://example.com">External</a>
  <a href="{{macro}}">Macro</a>
</main>
<script>
function fixUrls(root) {
    if (href === 'docs/help.html') {
        a.setAttribute('href', 'help.html');
        return;
    }
}
</script>
</body></html>
"""

HELP_HTML = f"""<!doctype html>
<html><head>
<style>body {{ color: #111; }}</style>
<script>/* inline theme switch */</script>
</head><body>
<h1>Help</h1>
<p>Short intro.</p>
<p>{LONG_HELP}</p>
</body></html>
"""


def load_checker():
    spec = importlib.util.spec_from_file_location("check_docs", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    spec.loader.exec_module(module)
    return module


class CheckDocsTest(unittest.TestCase):

    def setUp(self) -> None:
        self.checker = load_checker()
        self.tmp = tempfile.TemporaryDirectory()
        root = Path(self.tmp.name)
        docs = root / "docs"
        (docs / "img").mkdir(parents=True)
        (docs / "marketing").mkdir()
        (root / "INSTALLATION.md").write_text("# Installation\n", encoding="utf-8")
        (root / "README.md").write_text(READ_ME, encoding="utf-8")
        (docs / "index.html").write_text(INDEX_HTML, encoding="utf-8")
        (docs / "help.html").write_text(HELP_HTML, encoding="utf-8")
        (docs / "privacy-policy.html").write_text("<html></html>", encoding="utf-8")
        (docs / "img" / "one.png").write_bytes(b"PNG")
        (docs / "marketing" / "mastodon-demo.gif").write_bytes(b"GIF")

        self.root = root
        self.docs = docs
        self.img = docs / "img"
        self.checker.ROOT = root
        self.checker.README = root / "README.md"
        self.checker.DOCS = docs
        self.checker.INDEX = docs / "index.html"
        self.checker.HELP = docs / "help.html"
        self.checker.IMG_DIR = self.img
        self.checker.MANIFEST = self.img / "manifest.json"

    def tearDown(self) -> None:
        self.tmp.cleanup()

    def run_check(self, argv: list[str] | None = None) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with redirect_stdout(out), redirect_stderr(err):
            code = self.checker.main(argv or [])
        return code, out.getvalue(), err.getvalue()

    def write_manifest(self, data: object) -> None:
        (self.img / "manifest.json").write_text(
            json.dumps(data), encoding="utf-8"
        )

    def add_pair(self, state: str) -> None:
        (self.img / f"{state}-light.png").write_bytes(b"PNG")
        (self.img / f"{state}-dark.png").write_bytes(b"PNG")

    def valid_manifest(self, states: tuple[str, ...] | list[str] = REQUIRED_STATES) -> list[dict[str, str]]:
        entries: list[dict[str, str]] = []
        for state in states:
            entries.extend(
                [
                    {"state": state, "mode": "light", "file": f"{state}-light.png", "source": "emulator"},
                    {"state": state, "mode": "dark", "file": f"{state}-dark.png", "source": "emulator"},
                ]
            )
        return entries

    def write_full_manifest(self, *, with_help: bool = False) -> list[dict[str, str]]:
        states = list(REQUIRED_STATES)
        if with_help:
            states.append("help")
        for state in states:
            self.add_pair(state)
        entries = self.valid_manifest(states)
        self.write_manifest(entries)
        return entries

    # --- Grundfall ---------------------------------------------------------
    def test_the_fixture_is_green(self) -> None:
        code, out, err = self.run_check()

        self.assertEqual(code, 0, err)
        self.assertIn("README+Site", out)
        self.assertIn("0 Fehler", out)

    # --- Links und Bilder --------------------------------------------------
    def test_an_unresolved_relative_link_in_readme_fails(self) -> None:
        (self.root / "README.md").write_text(
            READ_ME + "\nSee [Missing](docs/missing.md).\n", encoding="utf-8"
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("docs/missing.md", err)

    def test_an_unresolved_image_in_the_site_fails(self) -> None:
        (self.docs / "index.html").write_text(
            INDEX_HTML.replace("img/one.png", "img/missing.png"), encoding="utf-8"
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("img/missing.png", err)

    def test_a_missing_docs_img_path_in_readme_fails(self) -> None:
        (self.root / "README.md").write_text(
            READ_ME + "\n![Gone](docs/img/gone.png)\n", encoding="utf-8"
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("docs/img/gone.png", err)

    def test_a_valid_reference_style_link_passes(self) -> None:
        (self.root / "README.md").write_text(
            READ_ME
            + "\nSee the [Guide][install-ref] and [Manual][help-ref].\n\n"
            + "[install-ref]: INSTALLATION.md\n"
            + "[help-ref]: docs/help.html\n",
            encoding="utf-8",
        )

        code, out, err = self.run_check()

        self.assertEqual(code, 0, err)
        self.assertIn("0 Fehler", out)

    def test_an_unresolved_reference_style_link_in_readme_fails(self) -> None:
        (self.root / "README.md").write_text(
            READ_ME + "\nSee [Missing][missing-ref].\n\n[missing-ref]: docs/missing.md\n",
            encoding="utf-8",
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("docs/missing.md", err)

    def test_unknown_site_route_fails_but_jekyll_route_passes(self) -> None:
        code, _, _ = self.run_check()
        self.assertEqual(code, 0)
        (self.docs / "index.html").write_text(
            INDEX_HTML.replace("privacy-policy", "no-such-page"), encoding="utf-8"
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("no-such-page", err)

    # --- Help-Erreichbarkeit und fixUrls -----------------------------------
    def test_help_unreachable_from_readme_and_site_fails(self) -> None:
        (self.root / "README.md").write_text(
            READ_ME.replace("[Help](docs/help.html)", "").replace(
                "The user manual is [docs/help.html](docs/help.html).", ""
            ),
            encoding="utf-8",
        )
        (self.docs / "index.html").write_text(
            INDEX_HTML.replace('<a href="help.html">Help</a>', ""), encoding="utf-8"
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("weder von README.md noch von der Site-Navigation", err)

    def test_readme_help_link_without_fixurls_mapping_fails(self) -> None:
        (self.docs / "index.html").write_text(
            INDEX_HTML.replace(
                "if (href === 'docs/help.html') {\n"
                "        a.setAttribute('href', 'help.html');\n"
                "        return;\n"
                "    }",
                "",
            ),
            encoding="utf-8",
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("fixUrls()", err)

    # --- Help-Textduplikat -------------------------------------------------
    def test_a_copied_help_block_of_200_chars_in_readme_fails(self) -> None:
        (self.root / "README.md").write_text(
            READ_ME + "\n## Copied\n\n" + LONG_HELP + "\n", encoding="utf-8"
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("kopierter Help-Textblock", err)

    def test_a_short_help_quote_below_the_limit_passes(self) -> None:
        (self.root / "README.md").write_text(
            READ_ME + "\n## Quote\n\n" + LONG_HELP[:80] + "\n", encoding="utf-8"
        )

        code, out, err = self.run_check()

        self.assertEqual(code, 0, err)
        self.assertIn("0 Fehler", out)

    # --- Offline-Fähigkeit -------------------------------------------------
    def test_an_external_script_src_in_help_fails(self) -> None:
        (self.docs / "help.html").write_text(
            HELP_HTML.replace(
                "<script>/* inline theme switch */</script>",
                '<script src="https://cdn.example/x.js"></script>',
            ),
            encoding="utf-8",
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("<script src>", err)

    def test_an_external_stylesheet_in_help_fails(self) -> None:
        (self.docs / "help.html").write_text(
            HELP_HTML.replace(
                "<style>",
                '<link rel="stylesheet" href="https://cdn.example/x.css"><style>',
            ),
            encoding="utf-8",
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("<link rel=stylesheet>", err)

    def test_an_external_css_import_in_help_fails(self) -> None:
        (self.docs / "help.html").write_text(
            HELP_HTML.replace(
                "<style>body { color: #111; }</style>",
                "<style>@import url(https://cdn.example/x.css); body { color: #111; }</style>",
            ),
            encoding="utf-8",
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("externe CSS-URL", err)
        self.assertIn("https://cdn.example/x.css", err)

    def test_an_external_css_url_in_inline_style_fails(self) -> None:
        (self.docs / "help.html").write_text(
            HELP_HTML.replace(
                "<style>body { color: #111; }</style>",
                "<style>body { background: url('https://cdn.example/bg.png'); }</style>",
            ),
            encoding="utf-8",
        )

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("externe CSS-URL", err)
        self.assertIn("https://cdn.example/bg.png", err)

    # --- Screenshot-Manifest ----------------------------------------------
    def test_absent_manifest_is_skipped_and_reported(self) -> None:
        code, out, _ = self.run_check()

        self.assertEqual(code, 0)
        self.assertIn("manifest fehlt", out)

    def test_a_complete_manifest_matching_flat_files_passes(self) -> None:
        self.write_full_manifest()

        code, out, err = self.run_check()

        self.assertEqual(code, 0, err)
        self.assertIn("manifest.json (30 Einträge)", out)

    def test_the_optional_help_pair_passes(self) -> None:
        self.write_full_manifest(with_help=True)

        code, out, err = self.run_check()

        self.assertEqual(code, 0, err)
        self.assertIn("manifest.json (32 Einträge)", out)

    def test_a_manifest_missing_a_required_state_fails(self) -> None:
        states = list(REQUIRED_STATES[:-1])
        for state in states:
            self.add_pair(state)
        self.write_manifest(self.valid_manifest(states))

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("Pflichtzustand 'settings-advanced-config' fehlt", err)

    def test_an_unknown_state_in_the_manifest_fails(self) -> None:
        self.write_full_manifest()
        self.add_pair("extra")

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("extra-light.png", err)

        self.write_manifest(self.valid_manifest([*REQUIRED_STATES, "extra"]))
        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("unbekannter Zustand 'extra'", err)

    def test_a_manifest_entry_pointing_to_a_missing_file_fails(self) -> None:
        self.write_full_manifest()
        (self.img / "ime-idle-dark.png").unlink()

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("Datei fehlt: docs/img/ime-idle-dark.png", err)

    def test_an_unlisted_screenshot_file_fails(self) -> None:
        self.write_full_manifest()
        self.add_pair("extra")

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("extra-light.png", err)
        self.assertIn("fehlt im Manifest", err)

    def test_a_manifest_entry_without_source_fails(self) -> None:
        self.write_full_manifest()
        entries = self.valid_manifest()
        del entries[0]["source"]
        self.write_manifest(entries)

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("source", err)

    def test_a_manifest_without_dark_partner_fails(self) -> None:
        self.write_full_manifest()
        entries = [
            entry
            for entry in self.valid_manifest()
            if not (entry["state"] == "ime-idle" and entry["mode"] == "dark")
        ]
        self.write_manifest(entries)

        code, _, err = self.run_check()

        self.assertEqual(code, 1)
        self.assertIn("kein dark-Bild", err)

    def test_invalid_manifest_json_is_exit_2(self) -> None:
        (self.img / "manifest.json").write_text("{not json", encoding="utf-8")

        code, _, err = self.run_check()

        self.assertEqual(code, 2)
        self.assertIn("Manifest nicht lesbar", err)

    # --- CLI ---------------------------------------------------------------
    def test_help_prints_usage_and_exits_zero(self) -> None:
        code, out, _ = self.run_check(["--help"])

        self.assertEqual(code, 0)
        self.assertIn("usage: check-docs.py", out)

    # --- Echter Baum -------------------------------------------------------
    def test_the_real_tree_is_green(self) -> None:
        checker = load_checker()
        checker.ROOT = REPO
        checker.README = REPO / "README.md"
        checker.DOCS = REPO / "docs"
        checker.INDEX = checker.DOCS / "index.html"
        checker.HELP = checker.DOCS / "help.html"
        checker.IMG_DIR = checker.DOCS / "img"
        checker.MANIFEST = checker.IMG_DIR / "manifest.json"
        out, err = io.StringIO(), io.StringIO()

        with redirect_stdout(out), redirect_stderr(err):
            code = checker.main([])

        self.assertEqual(code, 0, err.getvalue())
        self.assertIn("README+Site", out.getvalue())
        self.assertIn("0 Fehler", out.getvalue())


if __name__ == "__main__":
    sys.exit(unittest.main())
