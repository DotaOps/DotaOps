"""Tests for recompute_db.py and pgwire.py.

    python -I -m unittest discover -s tools/replay -p "test_*.py" -v

The unit tests need nothing. The database tests need the local stack (127.0.0.1:54322) with TI 2026 (league 19719)
replayed, and are skipped otherwise. Each one alters rows inside a transaction, runs the recompute in that same
transaction and rolls back, so the data is never changed. A REFRESH inside the transaction locks the analytics
views until the rollback, which takes about a second.
"""

from __future__ import annotations

import json
import sys
import unittest
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import pgwire  # noqa: E402
import recompute_db  # noqa: E402
from recompute_db import Missing, kda, rate, replay_id, same, total  # noqa: E402

LEAGUE = 19719
REFRESH = ("refresh materialized view public.mv_player_metrics; refresh materialized view public.mv_team_metrics; "
           "refresh materialized view public.mv_hero_metrics; refresh materialized view public.mv_tournament_metrics;")


class ValueRules(unittest.TestCase):
    def test_replay_id_matches_java_name_based_uuid(self):
        # The id the replay command gave TI 2026 on the local stack.
        self.assertEqual("9af5e94a-3b25-38c5-98fd-28da9d55db70", replay_id("tournament:19719"))

    def test_missing_value_makes_the_total_missing_not_zero(self):
        self.assertEqual(7, total([3, 4], "kills"))
        result = total([3, None, 4], "kills")
        self.assertIsInstance(result, Missing)
        self.assertFalse(same(result, 7))
        self.assertFalse(same(result, 0))
        self.assertTrue(same(result, None))

    def test_kda_propagates_missing_and_follows_the_view_formula(self):
        self.assertIsInstance(kda(Missing("x"), 1, 1), Missing)
        self.assertEqual(Decimal("9"), kda(4, 5, 0))  # no deaths: kills + assists
        self.assertEqual(Decimal("0.13"), kda(0, 1, 8))  # 0.125 rounds half away from zero, not to even
        self.assertEqual(Decimal("3.33"), kda(4, 6, 3))

    def test_rate_rounds_half_up_and_is_null_without_games(self):
        self.assertEqual(Decimal("66.67"), rate(2, 3))
        self.assertEqual(Decimal("12.50"), rate(1, 8))
        self.assertIsNone(rate(0, 0))

    def test_numbers_compare_by_value_and_booleans_strictly(self):
        self.assertTrue(same(5, Decimal("5.00")))
        self.assertFalse(same(True, 1))
        self.assertFalse(same(None, 0))


class LocalOnly(unittest.TestCase):
    def test_remote_host_is_refused_before_connecting(self):
        with self.assertRaises(pgwire.RemoteDatabaseRefused):
            pgwire.connect("jdbc:postgresql://db.example.supabase.co:5432/postgres", "postgres", "x")

    def test_local_hosts(self):
        self.assertTrue(pgwire.Target.parse(pgwire.DEFAULT_URL).is_local)
        self.assertTrue(pgwire.Target.parse("postgresql://localhost:5432/postgres").is_local)
        self.assertFalse(pgwire.Target.parse("jdbc:postgresql://10.0.0.5:5432/postgres").is_local)


def _connect_or_skip() -> pgwire.Connection:
    try:
        conn = pgwire.connect(pgwire.DEFAULT_URL, "postgres", "postgres", timeout=5)
    except (OSError, pgwire.PgError) as error:
        raise unittest.SkipTest(f"local stack not reachable: {error}")
    loaded = conn.query(f"select 1 from public.tournaments where id = '{replay_id(f'tournament:{LEAGUE}')}'")
    if not loaded:
        conn.close()
        raise unittest.SkipTest("TI 2026 is not replayed on the local stack")
    return conn


class AlteredRowsAreDetected(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.conn = _connect_or_skip()
        with (Path(recompute_db.HERE) / "manifests" / "2026.json").open(encoding="utf-8") as handle:
            cls.manifest = json.load(handle)
        tid = replay_id(f"tournament:{LEAGUE}")
        # One player row and one game of TI, chosen deterministically.
        cls.row = cls.conn.query(
            "select mp.id::text, mp.match_game_id::text, p.opendota_account_id from public.match_players mp "
            "join public.match_games mg on mg.id = mp.match_game_id "
            "join public.matches m on m.id = mg.match_id join public.profiles p on p.id = mp.profile_id "
            f"where m.tournament_id = '{tid}' and mp.deaths > 0 order by mp.id limit 1")[0]
        cls.game = cls.conn.query(
            "select id::text, dota_match_id from public.match_games "
            f"where id = '{cls.row['match_game_id']}'")[0]

    @classmethod
    def tearDownClass(cls):
        cls.conn.close()

    def recompute_with(self, *statements: str) -> list[dict]:
        self.conn.query("begin")
        try:
            for statement in statements:
                self.conn.query(statement)
            checks, _ = recompute_db.run(self.conn, self.manifest, [LEAGUE])
        finally:
            self.conn.query("rollback")
        self.notes = checks.notes
        return checks.mismatches

    def fields(self, mismatches: list[dict]) -> set[str]:
        return {mismatch["field"] for mismatch in mismatches}

    def test_0_unaltered_data_matches(self):
        self.assertEqual([], self.recompute_with())

    def test_stale_view_after_a_changed_kill_count(self):
        mismatches = self.recompute_with(
            f"update public.match_players set kills = kills + 1 where id = '{self.row['id']}'")
        kills = [m["scope"] for m in mismatches if m["field"] == "mv kills"]  # the views were not refreshed
        self.assertTrue(any(" team " in scope for scope in kills), mismatches)
        self.assertTrue(any(" player " in scope for scope in kills), mismatches)

    def test_flipped_is_winner_is_caught_after_a_refresh(self):
        mismatches = self.recompute_with(
            f"update public.match_players set is_winner = not is_winner where id = '{self.row['id']}'", REFRESH)
        fields = self.fields(mismatches)
        self.assertIn("is_winner", fields)  # row against the manifest
        # Since V38 the views take the outcome from the game's winner, so the flag does not reach them.
        self.assertNotIn("mv wins", fields)

    def test_unknown_game_winner_is_left_out_not_counted_as_a_loss(self):
        # kills, deaths and assists are NOT NULL in the schema; the outcome is the nullable value that can go missing.
        mismatches = self.recompute_with(
            f"update public.match_games set winner_team_id = null where id = '{self.game['id']}'", REFRESH)
        fields = self.fields(mismatches)
        self.assertIn("winner_team", fields)  # the manifest knows the winner
        self.assertIn("games (base tables vs manifest)", fields)  # left out of the recomputed games
        self.assertIn("mv games_played (manifest roster)", fields)  # the manifest still knows the game
        # Since V38 the views leave the game out too, so they agree with the recompute over the rows.
        self.assertFalse([m for m in mismatches if m["field"] == "mv games_played" and " player " in m["scope"]])
        self.assertTrue(any("without a known winner" in note for note in self.notes), self.notes)

    def test_missing_duration_is_not_zero(self):
        mismatches = self.recompute_with(
            f"update public.match_games set duration_seconds = null where id = '{self.game['id']}'", REFRESH)
        duration = [m for m in mismatches if m["field"] == "duration_seconds"]
        self.assertEqual(1, len(duration), mismatches)
        self.assertIsNone(duration[0]["actual"])

    def test_swapped_game_winner_is_caught(self):
        mismatches = self.recompute_with(
            "update public.match_games set winner_team_id = case when winner_team_id = radiant_team_id "
            f"then dire_team_id else radiant_team_id end where id = '{self.game['id']}'", REFRESH)
        fields = self.fields(mismatches)
        self.assertIn("winner_team", fields)
        self.assertTrue(any(f.startswith("score_") and "games won" in f for f in fields))
        self.assertIn("wins (base tables vs manifest)", fields)

    def test_deleted_player_row_is_caught(self):
        mismatches = self.recompute_with(
            f"delete from public.match_players where id = '{self.row['id']}'", REFRESH)
        fields = self.fields(mismatches)
        self.assertIn("player rows", fields)
        self.assertIn("mv games_played (manifest roster)", fields)

    def test_rollback_left_the_data_unchanged(self):
        self.assertEqual([], self.recompute_with())


if __name__ == "__main__":
    unittest.main()
