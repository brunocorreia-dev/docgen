import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent / "src"))

from settings import Settings, load


class SettingsTest(unittest.TestCase):
    def test_defaults(self):
        settings = Settings("example")
        self.assertEqual(settings.chunk_kb, 256)
        self.assertEqual(settings.timeout, 30)
        self.assertEqual(settings.retries, 2)

    def test_out_of_range(self):
        for wrong in ({"chunk_kb": 0}, {"chunk_kb": 1025}, {"timeout": 301}, {"timeout": "30"}):
            with self.subTest(wrong), self.assertRaises(ValueError):
                Settings("example", **wrong)
        for wrong in (-1, 6):
            with self.subTest(retries=wrong), self.assertRaises(ValueError):
                Settings("example", retries=wrong)

    def test_reads_a_file(self):
        with tempfile.TemporaryDirectory() as folder:
            file = Path(folder, "settings.json")
            file.write_text('{"server": "example", "timeout": 5}', encoding="utf-8")
            self.assertEqual(load(file), Settings("example", timeout=5))


if __name__ == "__main__":
    unittest.main()
