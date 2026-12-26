import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent / "src"))

from converte import converte


class ConverteTest(unittest.TestCase):
    def test_cada_linha_vira_um_objeto(self):
        self.assertEqual(converte(["nome;preço", "lápis;2"]), [{"nome": "lápis", "preço": "2"}])

    def test_outro_separador(self):
        self.assertEqual(converte(["a,b", "1,2"], separador=","), [{"a": "1", "b": "2"}])

    def test_no_maximo_o_limite(self):
        self.assertEqual(len(converte(["a", "1", "2", "3"], limite=2)), 2)


if __name__ == "__main__":
    unittest.main()
