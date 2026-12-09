<#
.SYNOPSIS
Loads and checks the hosted demo database (docs/how-to/hosted-demo.md).

.DESCRIPTION
Reference  Builds a clean local copy of the demo in its own database on the local Supabase stack (fresh migrations,
           full replay, then the season's demo content from tools/replay/content/<season>.sql), runs recompute_db.py and recompute_advanced.py on it and stores its fingerprint
           (tools/replay/fingerprint.sql) as the expected value. Touches only that database.
Load       Runs the replay against the hosted database (migrations included), applies the season's demo content, then
           Check. Needs -ConfirmHostedLoad.
Check      Read-only: fingerprint and size of the hosted database, compared with the reference fingerprint.

The hosted connection comes only from the environment, never from a file:
  DOTAOPS_HOSTED_DB_URL       jdbc:postgresql://aws-<n>-<region>.pooler.supabase.com:5432/postgres?sslmode=require
  DOTAOPS_HOSTED_DB_USER      postgres.<project-ref>
  DOTAOPS_HOSTED_DB_PASSWORD  the project's database password
  DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID  (Load, optional) profile id of the demo organizer
psql runs inside the local database container, so the local stack must be running for every action.
#>
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("Reference", "Load", "Check")]
    [string] $Action,

    [string] $Season = "2026",

    [ValidatePattern("^[a-z_][a-z0-9_]*$")]
    [string] $ReferenceDatabase = "dotaops_reference",

    [string] $DbContainer = "supabase_db_dotaops",

    [int] $LocalPort = 54322,

    [string] $CacheDir = $env:DOTAOPS_REPLAY_CACHE_DIR,

    [int] $SizeLimitMb = 450,

    # The backend checkout whose replay runs. Defaults to backend/; pass a separate copy when another backend runs from
    # backend/target, because the replay compiles into its own target folder.
    [string] $BackendDir,

    [switch] $ConfirmHostedLoad
)

$ErrorActionPreference = "Stop"
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)

$repoRoot = Split-Path -Parent $PSScriptRoot
$backendDir = if ($BackendDir) { (Resolve-Path -LiteralPath $BackendDir).Path } else { Join-Path $repoRoot "backend" }
$replayDir = Join-Path $repoRoot "tools/replay"
$manifest = Join-Path $replayDir "manifests/$Season.json"
$fingerprintSql = Join-Path $replayDir "fingerprint.sql"
$hardeningSql = Join-Path $repoRoot "supabase/post_flyway_hardening.sql"
# Tournament descriptions, photos and prize pools and the players' bios (tools/replay/content.py). The replay resets
# them on every run, so they are applied after it; they are not part of the fingerprint.
$contentSql = Join-Path $replayDir "content/$Season.sql"
$referenceFile = Join-Path $replayDir "reports/fingerprint-$Season-reference.txt"
if (-not $CacheDir) {
    $CacheDir = Join-Path $repoRoot "replay-cache"
}

$sizeSql = @"
select 'all databases (the free-plan quota)' as what, pg_size_pretty(sum(pg_database_size(datname))) as size
from pg_database
union all
select 'this database', pg_size_pretty(pg_database_size(current_database()))
union all
select * from (
  select n.nspname || '.' || c.relname, pg_size_pretty(pg_total_relation_size(c.oid))
  from pg_class c join pg_namespace n on n.oid = c.relnamespace
  where c.relkind in ('r', 'm') and n.nspname not in ('pg_catalog', 'information_schema')
  order by pg_total_relation_size(c.oid) desc limit 6
) biggest;
"@
$sizeBytesSql = "select sum(pg_database_size(datname)) from pg_database;"

function Invoke-WithEnv([hashtable] $Vars, [scriptblock] $Body) {
    $saved = @{}
    foreach ($name in $Vars.Keys) {
        $saved[$name] = [Environment]::GetEnvironmentVariable($name, "Process")
        [Environment]::SetEnvironmentVariable($name, $Vars[$name], "Process")
    }
    try {
        & $Body
    } finally {
        foreach ($name in $saved.Keys) {
            [Environment]::SetEnvironmentVariable($name, $saved[$name], "Process")
        }
    }
}

function Assert-Container {
    $running = docker ps --filter "name=^$DbContainer$" --format "{{.Names}}"
    if ($running -ne $DbContainer) {
        throw "The local database container '$DbContainer' is not running. Start the local stack (supabase/README.md)."
    }
}

# psql inside the local database container. -e PGPASSWORD passes the variable from this process, so the password
# never appears on a command line.
function Invoke-Psql([string] $Conninfo, [string] $SqlFile, [string] $Sql, [switch] $Quiet) {
    $flags = @("-X", "-v", "ON_ERROR_STOP=1")
    if ($Quiet) {
        $flags += @("-q", "-At", "-F", " ")
    }
    if ($SqlFile) {
        $output = Get-Content -Raw -LiteralPath $SqlFile | docker exec -i -e PGPASSWORD $DbContainer psql $Conninfo @flags
    } else {
        $output = docker exec -i -e PGPASSWORD $DbContainer psql $Conninfo @flags -c $Sql
    }
    if ($LASTEXITCODE -ne 0) {
        throw "psql failed (exit $LASTEXITCODE)."
    }
    return $output
}

function Invoke-Replay([string] $JdbcUrl, [string] $User, [string] $Password, [bool] $AllowRemote, [string] $OrganizerId) {
    if (-not (Test-Path -LiteralPath (Join-Path $CacheDir "index.jsonl"))) {
        throw "Raw cache not found in '$CacheDir'. Pass -CacheDir or set DOTAOPS_REPLAY_CACHE_DIR."
    }
    $vars = @{
        SUPABASE_DB_URL                       = $JdbcUrl
        SUPABASE_DB_USER                      = $User
        SUPABASE_DB_PASSWORD                  = $Password
        DOTAOPS_REPLAY_MANIFEST               = $manifest
        DOTAOPS_REPLAY_CACHE_DIR              = (Resolve-Path -LiteralPath $CacheDir).Path
        DOTAOPS_REPLAY_LEAGUES                = ""
        DOTAOPS_REPLAY_REIMPORT               = "false"
        DOTAOPS_REPLAY_ALLOW_REMOTE_DATABASE  = $(if ($AllowRemote) { "true" } else { "false" })
        DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID   = $OrganizerId
        # The free plan's session pooler has a small pool; the replay is sequential anyway.
        DB_POOL_MAX_SIZE                      = "3"
        DB_POOL_MIN_IDLE                      = "1"
    }
    Invoke-WithEnv $vars {
        Push-Location $backendDir
        try {
            & .\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.profiles=replay"
            if ($LASTEXITCODE -ne 0) {
                throw "The replay ended with exit code $LASTEXITCODE (2: some games did not import cleanly; see its report)."
            }
        } finally {
            Pop-Location
        }
    }
}

function Get-HostedTarget {
    foreach ($name in "DOTAOPS_HOSTED_DB_URL", "DOTAOPS_HOSTED_DB_USER", "DOTAOPS_HOSTED_DB_PASSWORD") {
        if (-not [Environment]::GetEnvironmentVariable($name, "Process")) {
            throw "$name is not set. The hosted connection comes only from the environment (docs/how-to/hosted-demo.md)."
        }
    }
    $url = $env:DOTAOPS_HOSTED_DB_URL
    $match = [regex]::Match($url, "^jdbc:postgresql://(?<host>[^:/?]+)(:(?<port>\d+))?/(?<db>[^?]+)(\?(?<query>.*))?$")
    if (-not $match.Success) {
        throw "DOTAOPS_HOSTED_DB_URL is not a jdbc:postgresql://host:port/db URL."
    }
    $hostName = $match.Groups["host"].Value.ToLowerInvariant()
    $port = if ($match.Groups["port"].Success) { $match.Groups["port"].Value } else { "5432" }
    if ($hostName -in @("localhost", "127.0.0.1", "::1", "host.docker.internal")) {
        throw "DOTAOPS_HOSTED_DB_URL points at this machine. Use -Action Reference for a local load."
    }
    if ($port -eq "6543") {
        throw "Port 6543 is the transaction pooler, which breaks the backend's prepared statements. Use the session pooler (5432)."
    }
    if ($match.Groups["query"].Value -notmatch "(^|&)sslmode=(require|verify-ca|verify-full)") {
        throw "Add ?sslmode=require to DOTAOPS_HOSTED_DB_URL."
    }
    $sslmode = [regex]::Match($match.Groups["query"].Value, "sslmode=([a-z-]+)").Groups[1].Value
    return [pscustomobject]@{
        Url      = $url
        Host     = $hostName
        Conninfo = "host=$hostName port=$port dbname=$($match.Groups['db'].Value) user=$($env:DOTAOPS_HOSTED_DB_USER) sslmode=$sslmode connect_timeout=15"
    }
}

function Test-Fingerprint([string[]] $Actual) {
    if (-not (Test-Path -LiteralPath $referenceFile)) {
        Write-Warning "No reference fingerprint at $referenceFile. Run -Action Reference first."
        return $false
    }
    $expected = Get-Content -LiteralPath $referenceFile | Where-Object { $_ }
    $diff = Compare-Object -ReferenceObject $expected -DifferenceObject ($Actual | Where-Object { $_ })
    if ($diff) {
        Write-Host "Fingerprint differs from the reference:" -ForegroundColor Red
        $diff | ForEach-Object { Write-Host ("  {0} {1}" -f $(if ($_.SideIndicator -eq "<=") { "expected" } else { "actual  " }), $_.InputObject) }
        return $false
    }
    Write-Host "Fingerprint matches the reference ($($expected.Count) parts)." -ForegroundColor Green
    return $true
}

function Invoke-HostedCheck($Target) {
    Invoke-WithEnv @{ PGPASSWORD = $env:DOTAOPS_HOSTED_DB_PASSWORD } {
        Write-Host "Size of the hosted database:"
        Invoke-Psql -Conninfo $Target.Conninfo -Sql $sizeSql | Write-Host
        $bytes = [long](Invoke-Psql -Conninfo $Target.Conninfo -Sql $sizeBytesSql -Quiet)
        $fingerprint = Invoke-Psql -Conninfo $Target.Conninfo -SqlFile $fingerprintSql -Quiet
        $fingerprint | Write-Host
        $fingerprintOk = Test-Fingerprint $fingerprint
        $sizeMb = [math]::Round($bytes / 1MB)
        $sizeOk = $sizeMb -le $SizeLimitMb
        Write-Host ("Database size {0} MB (limit for this check {1} MB, free plan 500 MB)." -f $sizeMb, $SizeLimitMb) `
            -ForegroundColor $(if ($sizeOk) { "Green" } else { "Red" })
        if (-not ($fingerprintOk -and $sizeOk)) {
            exit 1
        }
    }
}

Assert-Container

switch ($Action) {
    "Reference" {
        if ($ReferenceDatabase -in @("postgres", "template0", "template1", "_supabase")) {
            throw "Refusing to rebuild '$ReferenceDatabase'."
        }
        $admin = @("-U", "supabase_admin", "-X", "-q", "-v", "ON_ERROR_STOP=1")
        Write-Host "Rebuilding the local database '$ReferenceDatabase' with Supabase's own schemas..."
        docker exec $DbContainer psql @admin -d postgres -c "drop database if exists $ReferenceDatabase with (force);" -c "create database $ReferenceDatabase owner postgres;"
        if ($LASTEXITCODE -ne 0) { throw "Could not recreate $ReferenceDatabase." }
        # auth, storage, extensions and the other Supabase schemas, without the app's schemas, as on a new project.
        # Statements that refer to the app's private schema fail here and are recreated by the migrations.
        docker exec $DbContainer sh -c "pg_dump -U supabase_admin -d postgres --schema-only -N public -N private | psql -U supabase_admin -X -q -d $ReferenceDatabase > /dev/null 2>&1"
        $setup = @"
do `$`$ declare r record; begin
  for r in select policyname from pg_policies where schemaname = 'storage' and policyname like 'dotaops%' loop
    execute format('drop policy %I on storage.objects', r.policyname);
  end loop;
end `$`$;
alter schema public owner to postgres;
grant usage on schema public to anon, authenticated, service_role;
alter default privileges for role postgres in schema public grant all on tables to anon, authenticated, service_role;
alter default privileges for role postgres in schema public grant all on functions to anon, authenticated, service_role;
alter default privileges for role postgres in schema public grant all on sequences to anon, authenticated, service_role;
select count(*) from pg_namespace where nspname in ('auth', 'storage', 'extensions');
"@
        $schemas = $setup | docker exec -i $DbContainer psql @admin -At -d $ReferenceDatabase
        if ($LASTEXITCODE -ne 0 -or ($schemas | Select-Object -Last 1) -ne "3") {
            throw "The Supabase schemas did not restore into $ReferenceDatabase."
        }

        $jdbc = "jdbc:postgresql://127.0.0.1:$LocalPort/$ReferenceDatabase"
        Write-Host "Replaying the season into $jdbc (migrations first)..."
        $started = Get-Date
        Invoke-Replay -JdbcUrl $jdbc -User "postgres" -Password "postgres" -AllowRemote $false -OrganizerId ""
        Write-Host ("Replay finished in {0:n0} s." -f ((Get-Date) - $started).TotalSeconds)
        Invoke-Psql -Conninfo "dbname=$ReferenceDatabase user=postgres" -SqlFile $hardeningSql -Quiet | Out-Null
        if (Test-Path -LiteralPath $contentSql) {
            Invoke-Psql -Conninfo "dbname=$ReferenceDatabase user=postgres" -SqlFile $contentSql -Quiet | Out-Null
        }

        Invoke-WithEnv @{ SUPABASE_DB_USER = "postgres"; SUPABASE_DB_PASSWORD = "postgres" } {
            & python -I (Join-Path $replayDir "recompute_db.py") --season $Season --db-url $jdbc
            if ($LASTEXITCODE -ne 0) { throw "recompute_db.py found mismatches." }
            & python -I (Join-Path $replayDir "recompute_advanced.py") --season $Season --cache $CacheDir --db-url $jdbc
            if ($LASTEXITCODE -ne 0) { throw "recompute_advanced.py found mismatches." }
        }

        $fingerprint = Invoke-Psql -Conninfo "dbname=$ReferenceDatabase user=postgres" -SqlFile $fingerprintSql -Quiet
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $referenceFile) | Out-Null
        Set-Content -LiteralPath $referenceFile -Value $fingerprint -Encoding ascii
        Write-Host "Reference fingerprint written to $referenceFile"
        Invoke-Psql -Conninfo "dbname=$ReferenceDatabase user=postgres" -Sql $sizeSql | Write-Host
    }

    "Load" {
        $target = Get-HostedTarget
        if (-not $ConfirmHostedLoad) {
            throw "Loading writes to the hosted database on '$($target.Host)'. Re-run with -ConfirmHostedLoad."
        }
        if (-not $env:DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID) {
            Write-Warning "DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID is not set: no organizer staff is added. Run Load again once the organizer exists."
        }
        Write-Host "Replaying the season into '$($target.Host)' (migrations first). This takes about an hour over the pooler."
        $started = Get-Date
        Invoke-Replay -JdbcUrl $target.Url -User $env:DOTAOPS_HOSTED_DB_USER -Password $env:DOTAOPS_HOSTED_DB_PASSWORD `
            -AllowRemote $true -OrganizerId $env:DOTAOPS_REPLAY_ORGANIZER_PROFILE_ID
        Write-Host ("Replay finished in {0:n0} min." -f ((Get-Date) - $started).TotalMinutes)
        Write-Host "Applying supabase/post_flyway_hardening.sql..."
        Invoke-WithEnv @{ PGPASSWORD = $env:DOTAOPS_HOSTED_DB_PASSWORD } {
            Invoke-Psql -Conninfo $target.Conninfo -SqlFile $hardeningSql -Quiet | Out-Null
            if (Test-Path -LiteralPath $contentSql) {
                Write-Host "Applying tools/replay/content/$Season.sql (descriptions, photos, bios)..."
                Invoke-Psql -Conninfo $target.Conninfo -SqlFile $contentSql -Quiet | Out-Null
            }
        }
        Invoke-HostedCheck $target
    }

    "Check" {
        Invoke-HostedCheck (Get-HostedTarget)
    }
}
