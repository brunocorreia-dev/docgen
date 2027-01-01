import unittest
from datetime import date

from horta_core.beds import Bed, InvalidBed, read_beds

ONE = '[{"nome": "Couve", "dias_entre_regas": 2, "litros": 8, "ultima_rega": "2026-03-07"}]'


class ReadBedsTest(unittest.TestCase):
    def test_reads_what_the_file_says(self) -> None:
        self.assertEqual(read_beds(ONE), [Bed("Couve", 2, 8, date(2026, 3, 7))])

    def test_refuses_a_bed_that_makes_no_sense(self) -> None:
        for name, days, litres in ((" ", 2, 8), ("Couve", 0, 8), ("Couve", 2, 0)):
            with self.subTest(name=name, days=days, litres=litres), self.assertRaises(InvalidBed):
                Bed(name, days, litres, date(2026, 3, 7))
