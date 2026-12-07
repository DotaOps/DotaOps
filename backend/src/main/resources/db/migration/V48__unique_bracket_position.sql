-- #152: a tournament stage has at most one match per round and bracket position.
--
-- Bracket generation already runs under the tournament row lock; this index makes the database refuse a duplicate
-- even from a path that forgets the lock. Matches without a bracket position (group stage, some replayed series)
-- are not covered.
--
-- Duplicates are not resolved here: matches carry results, imports and audit history, so the migration stops and
-- names them instead of choosing which to delete.

do $$
declare
  duplicate_count integer;
  example text;
begin
  select count(*), min(format('tournament %s, stage %L, round %s, position %s',
                              tournament_id, stage_name, round_number, bracket_position))
    into duplicate_count, example
  from (
    select tournament_id, stage_name, round_number, bracket_position
    from public.matches
    where bracket_position is not null
    group by tournament_id, stage_name, round_number, bracket_position
    having count(*) > 1
  ) duplicates;

  if duplicate_count > 0 then
    raise exception 'V48: % bracket positions hold more than one match (for example %). Resolve them before migrating.',
      duplicate_count, example;
  end if;
end
$$;

create unique index if not exists matches_bracket_position_idx
  on public.matches (tournament_id, stage_name, round_number, bracket_position)
  where bracket_position is not null;

comment on index public.matches_bracket_position_idx is
  'One match per tournament, stage, round and bracket position (#152).';
