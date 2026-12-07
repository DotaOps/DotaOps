create trigger audit_tournament_staff
after insert or update or delete on public.tournament_staff
for each row execute function private.write_audit_log();
