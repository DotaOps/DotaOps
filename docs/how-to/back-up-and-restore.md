# Back up and restore the database

Copy the whole database into two files, and bring it back into an empty Supabase stack.

> **Status:** current · **Verified:** 9 December 2026 on a local stack, on the code at `f24a113`. The hosted
> variant in the last section was not run.

## In short

- A backup is two SQL files: the schema and the data. They are made with the Supabase CLI.
- A restore goes into an **empty** database, **before** the backend starts.
- The data file contains password hashes and sign-in sessions. Treat it as a secret.

## What a backup holds

| In the backup | Not in the backup |
| --- | --- |
| Every table of the `public` and `private` schemas | The image files in storage |
| The accounts of Supabase Auth (`auth.users` and its tables) | The contents of the four `mv_*` views |
| Flyway's history, so the backend knows the schema version | The keep-alive job of the hosted demo |
| The list of storage buckets and files | The settings and secrets of the backend |

## Before you start

- The stack that you back up is running.
- You have a folder for the files **outside the repository**:

  ```powershell
  New-Item -ItemType Directory ..\dotaops-backup
  ```

## Back up

Run both commands in the repository root.

```powershell
npx --yes supabase@2.122.1 db dump --local -f ..\dotaops-backup\schema.sql
```

```powershell
npx --yes supabase@2.122.1 db dump --local -f ..\dotaops-backup\data.sql --use-copy --data-only -x storage.buckets_vectors,storage.vector_indexes
```

The `-x` option leaves out two empty tables of Supabase Storage. The restore may not write to them, and it stops
if they are in the file.

## Restore

1. **Stop the backend.** A running backend would write to the database during the restore.
2. Make sure that the target is empty: a new stack, or one that you stopped with `stop --no-backup` and started
   again.
3. Copy the two files into the database container:

   ```powershell
   docker cp ..\dotaops-backup\schema.sql supabase_db_dotaops:/tmp/schema.sql
   ```

   ```powershell
   docker cp ..\dotaops-backup\data.sql supabase_db_dotaops:/tmp/data.sql
   ```

4. Load them in one transaction. If anything fails, nothing is kept:

   ```powershell
   docker exec supabase_db_dotaops psql -U postgres --single-transaction --variable ON_ERROR_STOP=1 --file /tmp/schema.sql --file /tmp/data.sql
   ```

5. Fill the four views, which come back empty:

   ```powershell
   docker exec supabase_db_dotaops psql -U postgres -c "refresh materialized view public.mv_hero_metrics; refresh materialized view public.mv_player_metrics; refresh materialized view public.mv_team_metrics; refresh materialized view public.mv_tournament_metrics;"
   ```

6. Start the backend.

The data file turns triggers off while it loads. So the restore writes no audit rows of its own, and the audit log
comes back exactly as it was.

## Check that it worked

| Check | Expect |
| --- | --- |
| The backend's log at startup | `Successfully validated 56 migrations`, then `Schema "public" is up to date. No migration necessary.` |
| Sign in with an account from before the backup | It works, with the old password |
| Open a tournament and a game page | The same content as before |
| Change something, then count the rows of `audit_log` | One more row: the audit trigger is back |

The number of migrations is that of 9 December 2026.

## If it fails

| What you see | Cause | What to do |
| --- | --- | --- |
| `permission denied for table buckets_vectors` | The data file was made without `-x` | Make the data file again with the command above |
| `permission denied for parameter log_min_messages` | A roles file (`--role-only`) was loaded too | Leave it out. DotaOps creates no database roles of its own |
| `relation ... already exists` | The target is not empty | Start from an empty stack |
| Flyway reports a checksum mismatch at startup | A migration file of the code differs from the one that built the backup | Start the backend from the commit that made the backup |

## The hosted demo

- **Season data** needs no backup. The load in [hosted-demo.md](../hosted-demo.md), section 4, builds it again
  from the replay cache in 5 to 10 minutes.
- **Everything else** (accounts, teams and tournaments that people created) exists only in the database. Back it up
  with the same two commands, with `--db-url "<connection string>"` in place of `--local`. The CLI wants the
  password percent-encoded.
- Set the connection string in the shell for one session. Never write it into a file of the repository.
- After a restore into a new project, create the keep-alive job again
  ([hosted-demo.md](../hosted-demo.md), section 4.5) and copy the image files separately.

## How this page was checked

On 9 December 2026, on a local stack with the demo seed, one finished tournament and one imported game:

1. A fingerprint was taken: the row counts of 16 tables and an MD5 over the matches, the player rows and the audit
   log.
2. The two files were made, the stack was deleted with `stop --no-backup` and started empty.
3. The files were loaded, and the fingerprint was taken again. It was identical.
4. The backend started without running a migration, a demo player signed in, and a write added one audit row.

The first two rows of "If it fails" are the two errors that this test ran into. The other two were not reproduced.
The commands were run with the test stack's own container name and an absolute folder path.
