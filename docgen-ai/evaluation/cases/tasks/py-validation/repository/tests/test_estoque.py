import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent.parent / "src"))

from estoque import Estoque


class EstoqueTest(unittest.TestCase):
    def test_adicionar_e_retirar(self):
        estoque = Estoque()
        estoque.adicionar("caneta", 3)
        estoque.retirar("caneta", 1)
        self.assertEqual(estoque.quantidade("caneta"), 2)

    def test_item_desconhecido_tem_zero(self):
        self.assertEqual(Estoque().quantidade("borracha"), 0)


if __name__ == "__main__":
    unittest.main()
