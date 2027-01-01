import unittest
from datetime import date, timedelta

from horta_core.beds import Bed
from horta_core.watering import Rules, needs_water, week

RULES = Rules(enough_rain_mm=5.0)
TODAY = date(2026, 3, 10)


def bed(interval_days: int, days_ago: int) -> Bed:
    return Bed("Couve", interval_days, 8, TODAY - timedelta(days=days_ago))


class NeedsWaterTest(unittest.TestCase):
    def test_waits_for_the_days_between_waterings(self) -> None:
        self.assertFalse(needs_water(bed(2, 1), TODAY, 0, RULES))
        self.assertTrue(needs_water(bed(2, 2), TODAY, 0, RULES))
        self.assertTrue(needs_water(bed(2, 9), TODAY, 0, RULES))

    def test_a_day_of_rain_replaces_the_watering(self) -> None:
        self.assertFalse(needs_water(bed(1, 3), TODAY, 12, RULES))

    def test_a_drizzle_does_not(self) -> None:
        self.assertTrue(needs_water(bed(1, 3), TODAY, 1.5, RULES))


class WeekTest(unittest.TestCase):
    def test_counts_from_the_last_watering_of_the_plan(self) -> None:
        plan = week([bed(3, 2)], TODAY, RULES)

        watered = [day.day for day, beds in plan.items() if beds]
        self.assertEqual(len(plan), 7)
        self.assertEqual(watered, [11, 14])
