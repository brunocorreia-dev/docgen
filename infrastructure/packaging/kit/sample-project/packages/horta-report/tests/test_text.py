import unittest
from datetime import date

from horta_core.beds import Bed
from horta_report.text import day_list, week_list

DAY = date(2026, 3, 10)
BEDS = [Bed("Alface", 1, 6, date(2026, 3, 9)), Bed("Alecrim", 5, 2.5, date(2026, 3, 5))]


class DayListTest(unittest.TestCase):
    def test_lists_the_beds_and_the_total(self) -> None:
        self.assertEqual(
            day_list(DAY, BEDS),
            "Rega de 10/03/2026\n- Alface: 6 L\n- Alecrim: 2.5 L\nTotal: 8.5 L",
        )

    def test_says_when_there_is_nothing_to_do(self) -> None:
        self.assertIn("Nenhum canteiro", day_list(DAY, []))


class WeekListTest(unittest.TestCase):
    def test_has_a_line_for_each_day(self) -> None:
        plan = {DAY: BEDS, date(2026, 3, 11): []}

        self.assertEqual(week_list(plan), "ter 10/03: Alface, Alecrim\nqua 11/03: -")
