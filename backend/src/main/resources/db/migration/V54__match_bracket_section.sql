-- A match's place in a double-elimination bracket: the upper or lower bracket, the grand final or a third-place match.
--
-- Rounds count within a section ("Lower bracket round 1"), so the bracket-position index of V48 now includes it: the
-- upper and the lower bracket each have a round 1 with a position 1. A match without a section is in the main bracket
-- of a single-elimination stage, as every bracket the organizer tools generate is.

alter table public.matches
  add column if not exists bracket_section text;

alter table public.matches
  drop constraint if exists matches_bracket_section_check;

alter table public.matches
  add constraint matches_bracket_section_check
  check (bracket_section is null or bracket_section in ('upper', 'lower', 'grand_final', 'third_place'));

comment on column public.matches.bracket_section is
  'upper, lower, grand_final or third_place; null for the main bracket of a single-elimination stage or a group match.';

drop index if exists public.matches_bracket_position_idx;

create unique index matches_bracket_position_idx
  on public.matches (tournament_id, stage_name, coalesce(bracket_section, ''), round_number, bracket_position)
  where bracket_position is not null;

comment on index public.matches_bracket_position_idx is
  'One match per tournament, stage, bracket section, round and bracket position (#152).';

-- Public like the round and position (V45).
grant select (bracket_section) on public.matches to anon, authenticated;
