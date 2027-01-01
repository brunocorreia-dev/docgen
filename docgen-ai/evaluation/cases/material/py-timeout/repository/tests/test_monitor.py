import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent / "src"))

import monitor


class MonitorTest(unittest.TestCase):
    def test_site_no_ar(self):
        self.assertEqual(monitor.situacao(lambda *_: None, "https://loja.example"), "no ar")

    def test_tenta_outra_vez(self):
        respostas = iter([TimeoutError, None])

        def abrir(endereco, espera):
            if erro := next(respostas):
                raise erro

        self.assertEqual(monitor.situacao(abrir, "https://loja.example"), "no ar")


if __name__ == "__main__":
    unittest.main()
