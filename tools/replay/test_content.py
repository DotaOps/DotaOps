"""Check the SQL emitted by content.py without connecting to a database."""

import json
import unittest
from pathlib import Path

import content


class SeasonContentTest(unittest.TestCase):
    def test_batch_is_scoped_and_quotes_each_field(self):
        events = {
            "summer": {"description": "Winner's cup", "prize_pool": "100 EUR", "image_url": "one.jpg"},
            "winter": {"description": "Final", "prize_pool": "200 EUR", "image_url": "two.jpg"},
        }
        sql = content.render("2026", "season's demo", events, {42: "Player's bio"})
        self.assertEqual(sql.count("update public.tournaments"), 1)
        self.assertIn("('summer', 'Winner''s cup', '100 EUR', 'one.jpg'),", sql)
        self.assertIn("('winter', 'Final', '200 EUR', 'two.jpg')", sql)
        self.assertIn("where t.slug = c.slug and t.settings->>'dataset' = 'season''s demo';", sql)
        self.assertIn("set bio = 'Player''s bio' where opendota_account_id = 42;", sql)

    def test_empty_season_produces_no_empty_values_list(self):
        sql = content.render("2026", "empty", {}, {})
        self.assertNotIn("update ", sql)
        self.assertTrue(sql.endswith("commit;\n"))

    def test_checked_in_tournaments_match_generator(self):
        root = Path(__file__).resolve().parent
        season = "2026"
        manifest = json.loads((root / "manifests" / f"{season}.json").read_text(encoding="utf-8"))
        generated = content.render(season, manifest["dataset"], content.SEASONS[season], {})
        stored = (root / "content" / f"{season}.sql").read_text(encoding="utf-8")
        self.assertEqual(stored.partition("update public.profiles")[0].rstrip(),
                         generated.partition("commit;")[0].rstrip())
