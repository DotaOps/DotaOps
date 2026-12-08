# DotaOps

DotaOps je aplikacija za organizacijo Dota 2 turnirjev, prijavo ekip, vodenje tekem in kasnejso analitiko podatkov iz OpenDota. Projekt je razdeljen na Next.js frontend, Spring Boot backend in Supabase Postgres bazo.

## Quick Start

Najhitrejsi lokalni zagon celotnega okolja:

```powershell
cd C:\DotaOpsProjekt\DotaOps
docker compose up --build
```

Privzeti naslovi:

- Frontend: `http://localhost:3000`
- Backend API: `http://localhost:8080/api`
- Backend health: `http://localhost:8080/api/health`

Za ustavitev okolja:

```powershell
docker compose down
```

## Docker Zagon

Docker zagon uporablja root `.env` za backend in skupne nastavitve. Pred prvim zagonom pripravite `.env` po navodilih v poglavju Environment Datoteke.

```powershell
docker compose down
docker compose up --build
```

Ce zelite zagnati containerje v ozadju:

```powershell
docker compose up -d --build
```

## Lokalni Frontend/Backend Zagon

Backend:

```powershell
cd C:\DotaOpsProjekt\DotaOps\backend
.\mvnw.cmd spring-boot:run
```

Frontend:

```powershell
cd C:\DotaOpsProjekt\DotaOps\frontend
npm install
npm run dev
```

## Demo Logini

Ce je demo seed nalozen, lahko za lokalno preverjanje uporabite:

- Organizer: `demo.organizer@dotaops.local`
- Playerji: `demo.player1@dotaops.local` do `demo.player30@dotaops.local`
- Geslo: `DotaOpsDemo123!`

Podrobnosti o demo seedu so v `docs/backend-demo-seed.md`.

## API Dokumentacija

Krovni seznam API dokumentacije je v `docs/api/README.md`.

Canonical model vlog, privacy pravil in trust boundaryja je v [`docs/security-and-role-model.md`](docs/security-and-role-model.md).

Canonical DotaOps 1.0 release baseline, branch strategy in deployment traceability pravila so v [`docs/release-baseline.md`](docs/release-baseline.md).

Canonical analytics source, linkage, scope, lifecycle in data-quality pogodba je v [`docs/analytics-source-and-scope.md`](docs/analytics-source-and-scope.md).

## E2E Smoke Testi

Frontend ima minimalne Cypress smoke teste za public strani, protected route gate in demo player/organizer prijavo.
Pred zagonom mora aplikacija teci na `http://localhost:3000`; za auth smoke teste mora biti nalozen demo seed.

```powershell
cd C:\DotaOpsProjekt\DotaOps\frontend
npm run e2e
```

Demo prijavne podatke lahko preglasite z okolijskimi spremenljivkami:

```powershell
cd C:\DotaOpsProjekt\DotaOps\frontend
$env:CYPRESS_DEMO_PLAYER_EMAIL="demo.player1@dotaops.local"
$env:CYPRESS_DEMO_ORGANIZER_EMAIL="demo.organizer@dotaops.local"
$env:CYPRESS_DEMO_PASSWORD="DotaOpsDemo123!"
npm run e2e
```

Ce spremenljivke niso nastavljene, Cypress uporabi lokalne demo-seed vrednosti iz `frontend/cypress.config.ts`. Te fallback vrednosti so namenjene samo lokalnemu demo okolju.

Admin racuna seed nima, zato se admin testi (primerjava ekip v admin analitiki) preskocijo, dokler ne nastavite `$env:CYPRESS_DEMO_ADMIN_EMAIL`. Organizer od 6. 12. 2026 nima analitike.

Za interaktivni Cypress runner:

```powershell
npm run e2e:open
```

## Tehnologije

- Frontend: Next.js 16 App Router, React 19, TypeScript
- Backend: Spring Boot 4, Java 21, Maven Wrapper
- Baza: Supabase Postgres
- Migracije: Flyway v Spring Boot backendu
- Auth/session helperji: `@supabase/ssr`
- Zunanji podatki: OpenDota API

## Struktura projekta

```text
DotaOps/
  backend/      Spring Boot API, varnostna konfiguracija, Flyway migracije
  frontend/     Next.js App Router aplikacija
  supabase/     Supabase lokalna/projektna konfiguracija in navodila
  .env.example  Primer root environment nastavitev
```

Pomembne datoteke:

- `frontend/src/app/` vsebuje strani aplikacije.
- `frontend/src/lib/api.ts` je vstopna tocka za klice na Spring Boot API.
- `frontend/src/lib/supabase/` vsebuje Supabase browser/server/proxy helperje.
- `frontend/src/proxy.ts` osvezuje Supabase auth session cookie-je.
- `backend/src/main/resources/application.properties` bere root `.env`.
- `backend/src/main/resources/db/migration/` vsebuje Flyway migracije za bazo.
- `supabase/config.toml` je Supabase lokalna konfiguracija.

## Zahteve

Namesti:

- Node.js 20 ali novejsi
- npm
- Java 21
- Git

Maven ni treba namescati globalno, ker backend uporablja `mvnw.cmd`.

## Environment Datoteke

Root `.env` se uporablja za backend in skupne nastavitve. Ustvari ga iz primera:

```powershell
cd C:\DataOpsProjekt\DotaOps
Copy-Item .env.example .env
```

V `.env` dopolni vsaj:

```properties
SUPABASE_DB_URL=jdbc:postgresql://aws-0-eu-west-1.pooler.supabase.com:5432/postgres?sslmode=require
SUPABASE_DB_USER=postgres.<projectRef>
SUPABASE_DB_PASSWORD=YOUR_DATABASE_PASSWORD
SPRING_FLYWAY_ENABLED=true
OPENDOTA_API_BASE_URL=https://api.opendota.com/api
OPENDOTA_API_KEY=
OPENDOTA_CONNECT_TIMEOUT=2s
OPENDOTA_READ_TIMEOUT=5s
OPENDOTA_RETRY_MAX_ATTEMPTS=3
OPENDOTA_RETRY_BACKOFF=250ms

NEXT_PUBLIC_SUPABASE_URL=https://<projectRef>.supabase.co
NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY=YOUR_SUPABASE_PUBLISHABLE_KEY
NEXT_PUBLIC_API_URL=http://localhost:8080/api
FRONTEND_AUTH_REDIRECT_URL=http://localhost:3000/profile
```

Frontend ima svoj `.env.local`, ker Next.js bere env datoteke iz `frontend/` mape:

```powershell
cd C:\DataOpsProjekt\DotaOps\frontend
Copy-Item .env.example .env.local
```

V `frontend/.env.local` nastavi:

```properties
NEXT_PUBLIC_API_URL=http://localhost:8080/api
NEXT_PUBLIC_SUPABASE_URL=https://<projectRef>.supabase.co
NEXT_PUBLIC_SUPABASE_PUBLISHABLE_KEY=YOUR_SUPABASE_PUBLISHABLE_KEY
```

Nikoli ne commitaj `.env`, `.env.local`, database gesel ali server-side secret keyev.

## Supabase Povezava

Za backend uporabljamo Supabase Session Pooler, ker deluje prek IPv4:

```text
host: aws-0-eu-west-1.pooler.supabase.com
port: 5432
database: postgres
user: postgres.<projectRef>
```

JDBC oblika za Spring Boot:

```properties
SUPABASE_DB_URL=jdbc:postgresql://aws-0-eu-west-1.pooler.supabase.com:5432/postgres?sslmode=require
```

Ne uporabljaj direct cloud connection stringa `db.<projectRef>.supabase.co`, razen ce je okolje namenoma na IPv6 ali ima Supabase IPv4 add-on.

Za varno lokalno diagnostiko remote Supabase okolja glej `docs/local-supabase-development.md`.

## OpenDota Konfiguracija

Backend bere OpenDota nastavitve iz root `.env` oziroma okolja:

```properties
OPENDOTA_API_BASE_URL=https://api.opendota.com/api
OPENDOTA_API_KEY=
OPENDOTA_CONNECT_TIMEOUT=2s
OPENDOTA_READ_TIMEOUT=5s
OPENDOTA_RETRY_MAX_ATTEMPTS=3
OPENDOTA_RETRY_BACKOFF=250ms
```

`OPENDOTA_API_KEY` je opcijski in mora ostati samo na backend/server strani. Ne dodajaj ga v frontend okolje, response DTO-je ali loge.

### Hero reference sync

Dota heroji se ne vnasajo rocno s SQL inserti. Backend jih sinhronizira iz OpenDota endpointa `/heroes` v tabelo `public.heroes`, kjer je stabilni unique kljuc `dota_hero_id`.

Rocni sync sprozi admin uporabnik:

```http
POST /api/admin/heroes/sync
```

Endpoint je pod `/api/admin/**` in zahteva backend admin vlogo. V deploy okolju naj ostane za admin/server tok, ne za javni frontend tok.

Primer response:

```json
{
  "data": {
    "syncedCount": 124,
    "insertedCount": 0,
    "updatedCount": 124,
    "startedAt": "2026-05-21T09:00:00Z",
    "finishedAt": "2026-05-21T09:00:02Z"
  }
}
```

Sync je idempotenten: ponovni zagon ne podvoji herojev, ampak obstojece zapise posodobi po `dota_hero_id`. `image_url` in `icon_url` sta deterministicno izpeljana iz OpenDota `name`, na primer `npc_dota_hero_antimage` uporabi asset `antimage.png`. Priporoceno je sync zagnati po prvem deployu oziroma po migracijah, nato periodicno ali kadar se spremenijo referencni podatki. Match import pri shranjevanju `match_players` uporabi `heroes.dota_hero_id` za nastavitev `match_players.hero_id`; ce hero se ni znan, import ne pade, `dota_hero_id` pa ostane zapisan za diagnostiko.

### Match import lifecycle

Samostojni import OpenDota igre sprozi admin:

```http
POST /api/match-imports
Content-Type: application/json

{
  "dotaMatchId": "7894561230"
}
```

Import je idempotenten po `dotaMatchId`: isti OpenDota match id uporablja isti `match_imports` zapis in ne ustvarja podvojenih importov. POST import samo postavi v vrsto (`queued`) in takoj vrne zapis; igro prenese in shrani ozadni worker (#159). Ce je import ze `queued`, `processing` ali `ready`, POST vrne obstojeci zapis brez ponovnega uvoza. Ce je import v `error`, ga isti POST ponovno postavi v vrsto na istem `match_imports.id`; na voljo je tudi:

```http
POST /api/match-imports/{id}/retry
```

Retry sme admin ali globalni ORGANIZER, ki upravlja turnir, s katerim je import povezan.

#### Ozadni worker

`MatchImportWorker` vsakih `dotaops.imports.worker.poll-interval` (privzeto 5 s) prevzame najvec `batch-size` zapadlih importov. Prevzem uporablja `FOR UPDATE SKIP LOCKED`, `lease_expires_at` in `claim_token`, zato vec instanc backend-a ne obdela istega importa, prevzem obstalega workerja pa po izteku lease-a prevzame drug. Zacasne napake providerja (`RATE_LIMITED`, `PROVIDER_UNAVAILABLE`, `PROVIDER_TIMEOUT`) gredo nazaj v vrsto z eksponentnim backoffom (`retry-backoff`, najvec `max-retry-backoff`) do `max-attempts`; ostale napake import takoj koncajo v `error`. Import, katerega lease vedno znova poteka, se po `max-attempts` konca s `PROCESSING_ABANDONED`. Zahtevki na OpenDota so razmaknjeni vsaj za `min-request-interval`. Import, katerega Dota match id ni stevilka, worker ne prevzame, ampak ga konca z `MATCH_NOT_FOUND` (API takih ne ustvari). Worker izklopis z `DOTAOPS_IMPORT_WORKER_ENABLED=false` (testi in replay ga poganjajo eksplicitno).

#### Vir podatkov in surovi payload

Worker igro privzeto prenese z OpenDota (`DOTAOPS_IMPORT_PAYLOAD_SOURCE=live`). Z `cache` jo prebere iz lokalnega surovega cache-a, ki ga napolni `tools/replay/fetch.py` (mapa `DOTAOPS_REPLAY_CACHE_DIR`, privzeto `../replay-cache`; pogodba je opisana v `tools/replay/README.md`). Datoteka, katere SHA-256 se ne ujema z `index.jsonl`, je zavrnjena z `INVALID_PROVIDER_RESPONSE`, manjkajoca igra pa z `MATCH_NOT_FOUND`. `DOTAOPS_IMPORT_RAW_RETENTION=full` (privzeto) shrani celoten payload v bazo; `stub` namesto surovega odgovora in `raw_player` shrani le provenance (vir, cache kljuc, SHA-256, OpenDota verzija), surovi podatki pa ostanejo v cache-u. Provenance je v obeh primerih zapisan v `match_imports.metadata`. Produkcija uporablja `live` in `full`, replay sezone `cache` in `stub`.

#### Replay profesionalne sezone

Profil `replay` nalozi sezono iz `tools/replay/manifests/<sezona>.json` v lokalno bazo (ekipe, igralci, turnirji, serije) in vse igre uvozi prek workerja iz surovega cache-a, nato se ustavi. Ukaz zavrne bazo, ki ni na tem racunalniku. Navodila in pravila so v `tools/replay/README.md`.

#### Povezovanje iger s serijo (#157)

Upravitelj turnirja (globalni ORGANIZER z owner/organizer pravico ali ADMIN) poveze OpenDota igro z igro serije:

```http
GET    /api/organizer/matches/{matchId}/games
POST   /api/organizer/matches/{matchId}/games          {"dotaMatchId": "...", "gameNumber": 2, "radiantTeamId": "..."}
POST   /api/organizer/matches/{matchId}/games/series   {"dotaMatchIds": ["...", "..."]}
PUT    /api/organizer/matches/{matchId}/games/{gameNumber}/sides   {"radiantTeamId": "..."}
DELETE /api/organizer/matches/{matchId}/games/{gameNumber}
```

`gameNumber` in `radiantTeamId` sta neobvezna; brez stevilke igra dobi naslednjo prosto stevilko serije. Worker ob obdelavi doloci strani: najprej po `teams.opendota_team_id` iz payloada, nato po vsaj 3 od 5 igralcev v roster snapshotu prijave, nato po izbiri organizatorja. Ce strani ni mogoce dolociti, import konca z `SIDE_RESOLUTION_FAILED` in organizator izbere strani s `PUT .../sides`, kar import ponovno postavi v vrsto. Ekipe v payloadu, ki niso ekipi tekme, ali izbira, ki nasprotuje OpenDota team id-jem, vrnejo `SIDE_CONFLICT`. `match_games.side_source` hrani nacin dolocitve (`opendota_team`, `roster`, `organizer`).

Frontend lahko spremlja trenutno stanje in zgodovino:

```http
GET /api/match-imports/{id}
GET /api/match-imports/by-match/{dotaMatchId}
GET /api/match-imports/{id}/events
```

Response vsebuje `id`, `dotaMatchId`, `status`, `errorCode`, `errorMessage`, casovne oznake in `events`. `errorCode` je tehnicna kategorija napake OpenDota providerja, `errorMessage` pa je varen prikaz za frontend brez stack trace-a ali skrivnosti. Status `match_games.import_status` se ob povezani `match_game_id` sinhronizira z `match_imports.status`.

### Match import normalization

OpenDota raw match response se shrani samo za server/admin debug tok. Public/frontend response DTO-ji ne vracajo `raw_response`, `normalized_payload` ali `raw_player`.

Ob uspesnem importu backend normalizira podatke v relacijski tabeli:

- `match_games`: `dota_match_id`, `duration_seconds`, `started_at`, `finished_at`, `radiant_win`, `game_mode`, `lobby_type`, rezultat, `winner_side`, `import_status`, `raw_response` in `normalized_payload`.
- `match_players`: `match_game_id`, `player_slot`, `team_side`, `hero_id`, `dota_hero_id`, `dota_account_id`, `profile_id`, `steam_account_id`, K/D/A, GPM, XPM, damage, healing, last hits, denies, net worth, level, `duration_seconds` in `items`.

Analitika naj uporablja `match_games` in `match_players`, ne OpenDota raw JSON-a. `normalized_payload` vsebuje interni povzetek normalizacije, na primer `source`, `version`, `normalizedAt`, `playersNormalized`, `radiantPlayers`, `direPlayers` in `durationSeconds`.

Import je idempotenten po `dota_match_id`; playerji so idempotentni po `match_game_id + player_slot`. Ponovni import iste igre posodobi obstojece match/player zapise in ne ustvari podvojenih player slotov. Manjkajoc `account_id` ali manjkajoc lokalni profil igralca importa ne prekine; `dota_account_id`, `profile_id` in `steam_account_id` ostanejo `null`, kjer podatka ni mogoce povezati.

Pred match importom je priporocljivo zagnati hero sync. Ce `heroes.dota_hero_id` obstaja, se `match_players.hero_id` nastavi na interni hero zapis. Ce hero se ni sinhroniziran, import ne pade in `match_players.dota_hero_id` ostane zapisan za poznejso diagnostiko.

### Analytics

Analitika uporablja normalizirane tabele `match_games`, `match_players`, `heroes`, `teams`, `profiles`, `matches` in `tournaments`. OpenDota `raw_response`, `normalized_payload` in `raw_player` niso del javnega analytics API-ja.

Admin uporabnik lahko rocno sprozi refresh:

```http
POST /api/admin/analytics/refresh
```

Endpoint je pod `/api/admin/**` in zahteva backend admin vlogo. V realnem okolju mora biti dostopen samo zaupanja vrednim admin uporabnikom oziroma server operacijam.

Backend pri tem poklice DB funkcijo `private.refresh_dotaops_analytics()`. Response vsebuje `status`, `reason`, `requestedAt`, `completedAt`, `durationMs` in `message`. Po uspesnem match importu backend sprozi asinhroni refresh request z razlogom `match import ready: <dotaMatchId>`; ce ta refresh pade, import ostane `ready`, napaka pa se zabelezi v backend log.

Javni analytics endpointi so:

```http
GET /api/public/analytics/players
GET /api/public/analytics/teams
GET /api/public/analytics/heroes
GET /api/public/analytics/tournaments
GET /api/public/analytics/tournaments/{tournamentId}
```

Collection endpointi podpirajo filtre `tournamentId`, `teamId`, `profileId`, `heroId` in `limit`; podprta je tudi snake_case oblika `tournament_id`, `team_id`, `profile_id`, `hero_id`. Primeri:

```http
GET /api/public/analytics/players?tournamentId=<uuid>&profileId=<uuid>
GET /api/public/analytics/teams?tournament_id=<uuid>&team_id=<uuid>
GET /api/public/analytics/heroes?heroId=<uuid>
```

API vraca osnovne agregate, kot so `gamesPlayed`, `wins`, `losses`, `winRate`, KDA, skupni in povprecni kills/deaths/assists, GPM, XPM in hero damage, kjer so metrike smiselne. Tournament metrics vrne tudi `teamsCount`, `playersCount`, `heroesPickedCount`, `avgDurationSeconds`, `avgKillsPerGame`, `avgKda` in osnovni `mostPickedHeroes`.

Vsi javni analytics queryji filtrirajo samo turnirje z `tournaments.is_public = true`. Ce filter kaze na privaten ali neobjavljen turnir, public endpoint ne vrne njegovih podatkov.

### Notification outbox

Backend uporablja `notification_outbox` kot durable outbox za in-app obvestila ter za email in Discord. Tournament in match servisi v outbox zapisujejo samo poslovne dogodke; dejanska dostava je locena prek `NotificationDeliveryProvider` implementacij. Podrobnosti so v [docs/notifications.md](docs/notifications.md).

Outbox zapis trenutno nastane za:

- prijavo ekipe na turnir (`TEAM_APPLICATION_SUBMITTED`) za organizatorja,
- odobritev ekipe (`TEAM_APPLICATION_APPROVED`) za captaina,
- zavrnitev ekipe (`TEAM_APPLICATION_REJECTED`) za captaina,
- razpored tekme (`MATCH_SCHEDULED`) za captaina relevantnih ekip.

Prijavljen uporabnik bere svoja in-app obvestila:

```http
GET /api/me/notifications
POST /api/me/notifications/{id}/read
POST /api/me/notifications/read-all
```

Admin lahko rocno sprozi procesiranje queued outbox zapisov:

```http
POST /api/admin/notifications/outbox/process
```

Endpoint je pod `/api/admin/**` in zahteva backend admin vlogo. Queued zapise sicer sam obdeluje `NotificationOutboxWorker`. `IN_APP` provider queued zapis oznaci kot delivered, ker je obvestilo ze shranjeno v bazi.

`EMAIL` provider poslje sporocilo prek Resend HTTP API, `DISCORD` provider pa kot direktno sporocilo DotaOps bota uporabniku, ki je na profilu povezal svoj Discord racun (`/api/me/discord`). Kanala sta privzeto izklopljena; vklopita se z `DOTAOPS_NOTIFICATION_EMAIL_ENABLED` in `DOTAOPS_NOTIFICATION_DISCORD_ENABLED` ter kljuci iz okolja (`.env.example`). Izklopljen ali napacno nastavljen kanal zapisa nikoli ne oznaci kot delivered. Prehodne napake (rate limit, 5xx, timeout) se ponovijo z backoffom, trajne (nedosegljiv prejemnik, zavrnjeno sporocilo) zapis takoj koncajo; po petih neuspesnih poskusih je status `failed`. Retry logika uporablja `attempt_count`, `last_error` in `next_attempt_at`; v `last_error` in logih ni naslovov, kljucev ali odgovorov ponudnika.

Admin si lahko poslje testno obvestilo na vse kanale, ki ga dosezejo:

```http
POST /api/admin/notifications/test
```

## Zagon Backenda

Backend se zazene na `http://localhost:8080`.

```powershell
cd C:\DataOpsProjekt\DotaOps\backend
.\mvnw.cmd spring-boot:run
```

Health endpoint:

```text
http://localhost:8080/api/health
```

Actuator health:

```text
http://localhost:8080/actuator/health
```

Liveness je `/actuator/health/liveness`, readiness (s preverjanjem baze) `/actuator/health/readiness`, `/api/health` pa je alias za readiness. Metrike, logi, SLO in alarmi so opisani v [docs/observability.md](docs/observability.md).

Ko se backend zazene, Flyway migracije iz `backend/src/main/resources/db/migration/` ustvarijo shemo v Supabase bazi, ce se se niso izvedle.

## Frontend dependencies / UI setup

Ce frontend zaganjate lokalno brez Dockerja, po pullu v `frontend` mapi namestite oziroma osvezite npm pakete:

```bash
cd frontend
npm install
```

Na Windows lahko uporabite:

```powershell
cd frontend
npm.cmd install
```

Ce projekt zaganjate prek Dockerja, rocni `npm install` na host racunalniku ni potreben. Docker med buildom sam namesti dependencyje iz `frontend/package.json` in `frontend/package-lock.json`. Po pullu ponovno zgradite in zazenite containerje:

```bash
docker compose down
docker compose up --build
```

Frontend uporablja paket `gsap` za cinematic login teleport animacijo. Paket je deklariran v `frontend/package.json` in zaklenjen v `frontend/package-lock.json`, zato ga ni treba namescati rocno z locenim ukazom.

Pri prejsnjem homepage UI polish delu je bil kot opcijski UI/UX uporabljen:

- [ui-ux-pro-max-skill](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill)

Ta skill ni runtime dependency aplikacije. Za lokalni zagon frontenda zadostuje `npm install`; skill je uporaben samo kot dodatna oblikovalska pomoc pri nadaljnjem UI delu.

## Zagon Frontenda

Namesti pakete:

```powershell
cd C:\DataOpsProjekt\DotaOps\frontend
npm install
```

Zazeni razvojni server:

```powershell
npm run dev
```

Frontend je privzeto na:

```text
http://localhost:3000
```

Production deployment (hosted): https://dotaops-frontend.vercel.app/

Produkcijski uporabniski tokovi uporabljajo realne backend API-je. Legacy mock podatki v frontendu so namenjeni samo razvojnim/demo pomocnim komponentam in se ne smejo prikazovati kot realni podatki.

## Preverjanje Projekta

Frontend:

```powershell
cd C:\DataOpsProjekt\DotaOps\frontend
npm run lint
npm run typecheck
npm run build
```

Backend:

```powershell
cd C:\DataOpsProjekt\DotaOps\backend
.\mvnw.cmd test
```

## Baza In Migracije

Trenutni dogovor projekta:

- Backend je lastnik strukture baze.
- Flyway migracije so v `backend/src/main/resources/db/migration/`.
- Supabase mapa ne vsebuje seed/test podatkov.
- Testnih podatkov trenutno ne dodajamo v bazo.

Ce spreminjas shemo, dodaj novo Flyway migracijo v backend. Ne spreminjaj roke direktno v produkcijski Supabase bazi, razen ce ekipa izrecno doloci, da se sprememba nato prenese v migracijo.

## Supabase Mapa

`supabase/` vsebuje konfiguracijo in navodila za Supabase projekt:

- `config.toml` za lokalni Supabase setup
- `README.md` z dodatnimi Supabase navodili

Supabase GitHub integration je lahko povezan na repository, ampak ustvarjanje tabel trenutno vodi backend prek Flyway.

## GitHub

Repository:

```text
https://github.com/FilipKn/DotaOps
```

Pred pushom preveri:

```powershell
git status
```

Ne commitaj lokalnih artefaktov:

- `.env`
- `frontend/.env.local`
- `node_modules/`
- `.next/`
- `target/`
- `*.log`

Te datoteke so namenoma v `.gitignore`.

## Obicajen Razvojni Tok

1. Potegni zadnje spremembe iz GitHuba.
2. Preveri `.env` in `frontend/.env.local`.
3. Zazeni backend z `.\mvnw.cmd spring-boot:run`.
4. Zazeni frontend z `npm run dev`.
5. Odpri `http://localhost:3000`.
6. Pred commitom zazeni lint, typecheck, build in backend teste.

## Pogoste Tezave

Ce frontend ne vidi Supabase nastavitev, preveri `frontend/.env.local` in po spremembi ponovno zazeni `npm run dev`.

Ce backend ne pride do baze, preveri `SUPABASE_DB_PASSWORD`, session pooler URL in `SUPABASE_DB_USER`.

Ce je port `3000` zaseden, ustavi star Next.js proces ali zazeni frontend na drugem portu:

```powershell
npm run dev -- --port 3001
```

Ce je port `8080` zaseden, nastavi `SERVER_PORT` v root `.env`.

## Zagon z Dockerjem

Za hiter lokalni zagon celotnega okolja (backend + frontend) uporabite Docker in `docker-compose`.

1. Predpogoj: namestite `Docker` in `docker-compose` ter v korenu projekta napolnite `.env` (kopirajte iz `.env.example`). V `.env` nastavite Supabase povezavo in potrebne ključe.

2. Gradnja in zagon (iz korena projekta):

```bash
docker-compose up --build
```

To bo zgradilo slike za `backend` in `frontend` ter ju zagnalo na vratih:

- Backend: `http://localhost:8080`
- Frontend: `http://localhost:3000`

3. Če želite samo ponovno zgraditi backend ali frontend:

```bash
# rebuild only backend
docker-compose build backend
# rebuild only frontend
docker-compose build frontend
```

4. Zagon v ozadju:

```bash
docker-compose up -d --build
```

5. Ustavitev in odstranitev containerjev:

```bash
docker-compose down
```

Opombe:
- `NEXT_PUBLIC_API_URL` uporablja brskalnik, zato pri lokalnem Docker zagonu ostane `http://localhost:8080/api`.
- Server-side renderiranje znotraj frontend containerja uporablja `COMPOSE_NEXT_SERVER_API_URL`, ki je privzeto `http://backend:8080/api`. Nastavite jo le, ce backend tece izven Compose omrezja.
- `docker-compose` uporablja vrednosti iz vaše root `.env`; poskrbite, da so `SUPABASE_DB_URL`, `SUPABASE_DB_USER` in `SUPABASE_DB_PASSWORD` pravilno nastavljene za vašo Supabase bazo (ali uporabite lokalno Postgres, če želite).
- Če uporabljate Supabase v oblaku, bo aplikacija zahtevala ustrezne `NEXT_PUBLIC_SUPABASE_*` vrednosti za frontend (nastavite v root `.env` ali v `frontend/.env.local`).
- Volumni `./backend/src` in `./frontend/src` so nastavljeni kot volumi v `docker-compose` za razvojno izkušnjo (če želite hot-reload). Če želite čisto produkcijsko sliko, odstranite volumenne mape iz `docker-compose.yml`.
