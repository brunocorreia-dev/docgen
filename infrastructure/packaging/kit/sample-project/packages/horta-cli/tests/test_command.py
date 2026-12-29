import contextlib
import io
import tempfile
import unittest
from pathlib import Path

from horta_cli.command import main

BEDS = '[{"nome": "Couve", "dias_entre_regas": 2, "litros": 8, "ultima_rega": "2026-03-07"}]'


class CommandTest(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self._write("config/horta.toml", "[chuva]\nsuficiente_mm = 5.0\n")
        self._write("data/canteiros.json", BEDS)

    def _write(self, name: str, text: str) -> None:
        file = self.root / name
        file.parent.mkdir(exist_ok=True)
        file.write_text(text, encoding="utf-8")

    def _run(self, *arguments: str) -> tuple[int, str, str]:
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            code = main(list(arguments), self.root)
        return code, out.getvalue(), err.getvalue()

    def test_lists_what_to_water_today(self) -> None:
        code, out, _ = self._run("hoje", "--data", "2026-03-10")

        self.assertEqual(code, 0)
        self.assertIn("Couve: 8 L", out)

    def test_rain_empties_the_list(self) -> None:
        _, out, _ = self._run("hoje", "--data", "2026-03-10", "--chuva", "20")

        self.assertIn("Nenhum canteiro", out)

    def test_shows_the_week(self) -> None:
        _, out, _ = self._run("semana", "--data", "2026-03-10")

        self.assertEqual(len(out.splitlines()), 7)

    def test_says_which_bed_is_wrong(self) -> None:
        self._write("data/canteiros.json", BEDS.replace('"litros": 8', '"litros": 0'))

        code, _, err = self._run("hoje")

        self.assertEqual(code, 2)
        self.assertIn("Couve", err)
