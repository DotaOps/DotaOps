alter type public.dotaops_team_member_role add value if not exists 'hard_support';

alter table public.team_manual_players
    add column member_role public.dotaops_team_member_role;
