-- Analytics views off the Supabase Data API (task 06 / #145, after V40).
--
-- Browsers do not read these views: the frontend gets analytics and standings only through Spring (security model
-- section 8.3 and section 12 rule 10), and Spring connects as postgres, which keeps its access. Through RLS the views
-- were not usable anyway. v_player_metrics, v_team_metrics and v_hero_metrics join players to matches through
-- coalesce(mg.match_id, mp.match_id), which no index serves, and v_tournament_metrics materializes its CTE, so even a
-- read filtered to one tournament ran the RLS helpers on every match_players row in the database: 5 to 7 s on the local
-- season data, over the 3 s statement timeout of anon. public_match_import_status failed for both roles, because
-- match_imports.error_code (V20) was never granted to them, and import status is not public data anyway.
--
-- Changed: anon and authenticated (and PUBLIC, for completeness) lose every privilege on
--   * v_group_standings, v_player_metrics, v_team_metrics, v_hero_metrics, v_tournament_metrics and
--     public_match_import_status. They held SELECT (V16, V20, V24) and, from the schema's default privileges,
--     INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES and TRIGGER;
--   * mv_player_metrics, mv_team_metrics, mv_hero_metrics and mv_tournament_metrics. V38 cleaned the first three;
--     mv_tournament_metrics still gave anon TRUNCATE, REFERENCES and TRIGGER and authenticated INSERT, UPDATE, DELETE,
--     TRUNCATE, REFERENCES and TRIGGER.
-- Not changed: postgres and service_role keep their privileges. View definitions, security_invoker and the table
-- policies stay as they are, so a later grant would again read through RLS. match_imports.error_code stays ungranted.
--
-- The default privileges of the schema still give anon and authenticated SELECT, TRUNCATE, REFERENCES and TRIGGER on
-- every new table or view (V35 removed only INSERT, UPDATE and DELETE). A migration that drops and creates one of these
-- views again must revoke again. DatabasePolicyIntegrationTest fails if any view or materialized view in public grants
-- anything to anon or authenticated.

revoke all on table
  public.v_group_standings,
  public.v_player_metrics,
  public.v_team_metrics,
  public.v_hero_metrics,
  public.v_tournament_metrics,
  public.public_match_import_status,
  public.mv_player_metrics,
  public.mv_team_metrics,
  public.mv_hero_metrics,
  public.mv_tournament_metrics
from public, anon, authenticated;
