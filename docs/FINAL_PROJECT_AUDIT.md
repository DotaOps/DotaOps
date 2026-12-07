# DotaOps – zaključna tehnična in funkcionalna revizija

**Datum** 6. december 2026
**Lokalni pregled** `development` @ `219ed4b`
**Oddaljena kandidata** `development` @ `8f07da7` in `main` @ `f11611f`
**Objavljeno okolje** Vercel, Render in pregledani Supabase projekt DotaOps-demo, PostgreSQL 17.12

## A. Povzetek za odločitev

**NO-GO za celoten zagovor v trenutni postavitvi.** Javni del je pripravljen za prikaz. V brskalniku so delovali katalog turnirjev, zgodovina serij in iger, javne statistike z ohranjenim filtrom ter strani junaka, ekipe, igralca in posamezne igre. Obe dokumentirani prijavi na Vercelu sta dobili HTTP 400 iz Supabase Auth. V pregledani bazi ni dokumentiranih demo računov ali profila z vlogo `organizer`. Vsi turnirji v vzorcu so končani. Tako še ni potrjen demonstracijski tok, ki zajema ekipo, prijavo na turnir, odobritev in rezultat.

Supabase vsebuje **8 turnirjev, 427 končanih serij, 905 iger in 9.050 vrstic igralcev**. Na treh kombinacijah junaka in turnirja se neodvisni SQL izračun ujema z javnim API-jem za število iger, zmage, win rate, KDA, GPM in XPM. Na javni strani Hoodwink se z bazo ujemata tudi skupno število iger in win rate. Podatki zadostujejo za javno analitiko in zgodovinski prikaz tekem. Operativna demonstracija potrebuje dva preverjena računa in en pripravljen turnir.

Največji preostali varnostni nalogi sta oženje javnega dostopa do poslovnih polj in privilegijev DB ter posodobitev produkcijskih odvisnosti. Odvzem običajnega neposrednega poslovnega `INSERT/UPDATE/DELETE` je v Supabase katalogu potrjen. Pregled je našel preostale privilegije `TRUNCATE`, javni dostop na ravni celotnega profila in preširok `EXECUTE` na zasebnih funkcijah. Ti dokazi imajo različne pogoje dostopa, opisane v razdelku E. [#143](https://github.com/DotaOps/DotaOps/issues/143) · [#145](https://github.com/DotaOps/DotaOps/issues/145) · [#148](https://github.com/DotaOps/DotaOps/issues/148)

Zamrznite dodajanje funkcionalnosti. Realističen cilj je **2–3 delovne dni** za reproducibilen demo, izbrane varnostne popravke in ponovno validacijo. En dan je dovolj za pripravo prijav in vajo najkrajšega operativnega toka, če so na voljo skrbniški dostop, izolirano demo okolje in nameščena združljiva revizija.

### Obseg in načrt preverjanja

1. Popis repozitorija, lokalnih navodil, arhitekturnih odločitev, zahtev po iteracijah, GitHub Issues in različic.
2. Build in obstoječi testi na lokalnem commitu. CI dokazi so obravnavani po SHA.
3. Brskalniški tokovi in javni HTTP na objavljenem okolju. Supabase katalog, statistike in integriteta samo v transakcijah `READ ONLY`.
4. Uskladitev UI, API in SQL, nato razvrstitev napak, matrika zahtev, demo načrt in sklep.

Lokalni Git je bil na začetku čist. Lokalni `origin/development` je kazal na `219ed4b`, dejanski oddaljeni `development` pa ima še 53 commitov. PR #139 je bil 6. decembra že združen v `main` na `f11611f`. Lokalna migracija se konča pri V36, pregledani Supabase je na V43, na Vercelu pa obstaja novejši `/stats`, ki ga lokalni build sploh ne vsebuje. Brskalniških rezultatov zato ni mogoče pripisati lokalnemu commitu. Točen build SHA Vercel/Render ni bil potrjen z deployment metapodatki. [GitHub primerjava](https://github.com/DotaOps/DotaOps/compare/219ed4b...8f07da7) · [PR #139](https://github.com/DotaOps/DotaOps/pull/139)

### Kaj povezuje sistem

- Next.js App Router in React prikazujeta javne ter zaščitene strani. Supabase SSR vzdržuje sejo. Frontend kliče Spring API za poslovne operacije. Na objavljenem sistemu brskalnik kliče Render, Spring pa je kanonični pisec poslovnih podatkov.
- Spring Boot 4 na Javi 21 uporablja controllerje in DTO-je za HTTP, servise za validacijo, avtorstvo in transakcije ter JDBC repozitorije za poslovni SQL. Supabase JWT verifier preverja podpis, subjekt, issuer, audience in časovne zahteve. Poslovna vloga in dostop do posameznega objekta se ugotavljata na strežniku.
- Flyway verzionira shemo PostgreSQL. Supabase Auth in poslovni `profiles` sta povezana, ločen Steam tok pa dopušča tudi Steam-only profil. Kapetan je zmožnost znotraj ekipe. Globalne produktne vloge so PLAYER, ORGANIZER in ADMIN.
- OpenDota zagotovi identifikatorje in telemetrijo. Normalizirane igre in igralci napajajo poizvedbe in analitične poglede. Na lokalnem commitu je postopek uvoza vezan na zahtevo, novejši V37 dodaja delavca z najemom opravila. Obvestila temeljijo na outboxu, Storage podpira slike in podpisane prenose.
- Uporabljeni projektni viri so [README](../README.md), [backend vodič](backend-guide.md), [Supabase navodila](../supabase/README.md), [iteracija 1](reports/Iteracija_1_DotaOps_pregled.md), sedem poročil DOCX iz `docs/reports`, [API inventar](api/README.md), [model vlog](security-and-role-model.md), [pogodba o analitiki](analytics-source-and-scope.md), [release baseline](release-baseline.md) ter novejša [hosted-demo navodila](https://github.com/DotaOps/DotaOps/blob/f11611f/docs/hosted-demo.md).

## B. Ocene področij

Ocene merijo kombinacijo implementacije, izvedenih preverjanj in uporabnosti za zagovor. **9–10** pomeni preverjen običajni in robni tok na ciljni reviziji. **7–8** pomeni delujoč glavni del s konkretno omejitvijo. **5–6** pomeni potrjene dele ob vrzeli v pomembnem toku ali okolju. **0–4** pomeni potrjen blokiran ali manjkajoč bistveni tok. Pri zaščitenih funkcijah test servisa ali zgodovinski podatek štejeta manj kot prehojen tok od UI do baze.

| Področje | Ocena | Utemeljitev |
| --- | ---: | --- |
| Frontend | 7/10 | Lokalni build in typecheck uspešna. Objavljene javne strani, preusmeritve, filter in osnovna mobilna širina potrjeni. Zaščitenih workspaceov z demo računi ni bilo mogoče odpreti. |
| Backend | 8/10 | Lokalni paket in 549 testov uspešnih, javni status in API na Renderju delujeta. Zaščiteni write scenariji so na lokalnem commitu pokriti s testi na različnih ravneh, 56 integracijskih tu preskočenih. |
| Podatkovna baza | 7/10 | V1–V43 uspešne v zgodovini, RLS omogočen, povezave in deduplikacija v vzorcu uspešne. ACL in izbira demo vhodnih podatkov imata vrzeli. |
| Avtentikacija | 5/10 | Javni guard in zaščiten API za gosta delujeta. Dve dokumentirani geselski prijavi zavrnjeni, uspešna seja in Steam v objavljenem okolju ostajata nepreverjena. |
| Varnost | 5/10 | Potrjen odvzem običajnega poslovnega DML, obstajajo testi vlog. Potrjeni preširoki DB granti in zaznave produkcijskega npm audita. |
| Turnirski sistem | 6/10 | Javni katalog, zaključene serije in povezave do iger delujejo. Izvedba svežega turnirja, skupinske lestvice in napredovanje po vnosu rezultata ostajajo odprti za vajo. |
| Analitika | 8/10 | Javni prikaz, filtriranje in reprezentativni preračun potrjeni. Osebna analitika, Hero Mastery in Compare v ciljni seji ostajajo odprti. |
| OpenDota | 8/10 | Zunanji javni smoke, obstoječi testi odjemalca in 905 normaliziranih pripravljenih uvozov. Svež uvoz, ponovitev na cilju in obnovitev workerja po restartu tu niso bili izvedeni. |
| Demo podatki | 6/10 | Bogata javna analitika in končani turnirji. Ni preverjene prijave ali vnaprej pripravljenega aktivnega operativnega scenarija. |
| Testi | 7/10 | Širok lokalni backend regresijski nabor, PostgreSQL integracijska faza uspešna v novejšem CI. Cypress prijavni scenarij in zaščiteni poslovni E2E ne dajeta zelenega release dokaza. |
| Docker in deployment | 6/10 | Compose konfiguracija veljavna, objavljeni frontend in backend dosegljiva. Gradnje Docker slik in zagon na drugem računalniku niso potrjeni, SHA deploya ni razviden. |
| Dokumentacija | 7/10 | Zelo uporabne pogodbe, iteracije in novejša navodila za replay. Lokalni README in baseline opisujeta drug commit ter demo račune, ki na Vercelu ne delujejo. |
| Pripravljenost na zagovor | 5/10 | Javni del ima izvedljiv scenarij. Prijavljen player/organizer in operativni cikel sta še glavna manjkajoča dokaza. |

## C. Matrika zahtev in funkcionalnosti

**PASS** pomeni uspešen praktičen preizkus na navedeni ravni. **FAIL** pomeni opaženo napako. **PARTIAL** pomeni preverjen del ali delno implementacijo. **NOT TESTED** pomeni statični dokaz ali pokritost v kodi brez praktičnega dokaza za navedeni tok. **NOT IMPLEMENTED** in **NOT APPLICABLE** opisujeta odsotnost oziroma neuporaben obseg. Sklici na issues kažejo izvor zahtev. Pretekle iteracije določajo osnovni obseg, poznejši roadmap 1.0 pa dodatne cilje.

| Zahteva | Implementacija in praktični dokaz | Status | Osnovna zahteva in demo |
| --- | --- | --- | --- |
| Javni katalog in podrobnosti turnirjev (#10, #56) | Vercel je prikazal vseh 8 končanih turnirjev, turnirske povezave, rezultate in povezave na posamezne igre. | PASS | Da, pokaži na Vercelu. |
| Javni URL neobstoječega turnirja | Vercel vrne 200 in generično stran z JS napako. Neobstoječa javna igra vrne 404. | FAIL | Za javno navigacijo manjša vrzel, obstoječi URL-ji delujejo. |
| Registracija (#3, #39) | Obrazec za PLAYER in ORGANIZER prikazan. Prazen submit blokira HTML validacija petih polj. Kreiranje oddaljenega Auth uporabnika ni bilo izvedeno. | PARTIAL | Prisotna, še brez potrditve registracije in email/redirect toka. |
| Login PLAYER/ORGANIZER (#7, #39) | Obe dokumentirani prijavi preizkušeni na Vercelu, dve zavrnitvi HTTP 400. | FAIL | Potreben za zasebni del zagovora. |
| Odjava, obnova in potek seje (#7, #71, #147) | Guard za gosta in testi verifierja. Živa prijava, odjava in refresh niso potrjeni. | PARTIAL | Potrebna vaja ob razpoložljivi seji. |
| Javni zaščitni rob (#7, #39) | Sedem zaščitenih URL-jev preusmeri na login, `GET /api/me/profile` brez seje 401. | PASS | Potrjen običajni guest gate. Scope drugih vlog ločeno odprt. |
| Profil, avatar, Steam povezava (#8, #23, #24, #40, #41, #70–72) | UI, API in testi obstajajo. Na Vercel prijavni strani ni bil viden Steam vstop. Prikaz in spreminjanje zasebnega profila ter Storage upload v cilju nepotrjena. | PARTIAL | Profil je jedro. Steam upload oziroma povezava naj bosta v živo le po vaji. |
| Ekipe, roster, vabila, kapetan (#9, #42, #43, #178) | Ustrezni servisi, UI in testi. Podatki imajo 38 ekip in nobenega profila v več aktivnih ekipah. | PARTIAL | Praktična demonstracija potrebuje prijavljenega kapetana. |
| Organizer ustvari, nastavi, objavi turnir (#11, #44) | Implementacija in testi so prisotni. Cikel v cilju ni bil izveden. | NOT TESTED | Osnovna in pred zagovorom potrebna vaja. |
| Prijava, odobritev/zavrnitev, check-in (#12, #45) | 121 zgodovinskih approved, brez check-in časa. Ni odprtega turnirja za vajo. | PARTIAL | Pripravi eno aktivno prijavo in 2–4 ekipe. |
| Turnirsko osebje, sodniške pravice (#13, #46) | Scoping in evidenca staff obstajata. Dokaz urejanja osebja iz aktualnega UI in samostojnih sodniških mutacij manjka. | PARTIAL | Organizer je potreben. Sodniški UI lahko ostane zunaj demonstracije, če obseg to dopušča. |
| Skupine, round-robin, lestvice (#14, #47) | Skupinski servis in DB testi obstajajo. V demu ni vrstic v `tournament_groups`. | PARTIAL | Lestvic iz replaya ni mogoče potrditi. Vadi na posebej pripravljenem primeru. |
| Single elimination, groups + playoff, bye in napredovanje (#15, #48, #50) | Lokalni generator uporablja single elimination. Vercel zgodovinski Bracket zavihek na dveh turnirjih prikaže runde in rezultate. Vseh 854 replay slotov je manual brez povezave na prejšnjo tekmo. | PARTIAL | Zgodovinski prikaz da. Svež rezultat z napredovanjem ostaja cilj vaje. |
| Razpored tekem, vnos/popravki rezultatov, zaključek (#16, #49, #51) | 427 serij in 905 iger se ujemajo s seštevki rezultatov. Servisna pravila v kodi in testih. | PARTIAL | Javni prikaz da. Organizatorski vnos in popravek na cilju še brez preizkusa. |
| Javni/privatni lifecycle (#145, #146) | V40 in V41 v oddaljeni bazi. Vzorčna baza nima zasebnega ali draft turnirja. Katalog potrjuje ločeno preostalo profilno vrzel. | PARTIAL | Pokaži javni primer. Izolacija drafta zahteva testni fixture. |
| OpenDota client, hero sync, uvoz, normalizacija (#18–20, #51–55, #157, #159) | En zunanji match smoke uspešen, obstoječi mock testi, DB ima 905 ready importov in 127 herojev. | PARTIAL | Razloži pot in pokaži že uvoženo igro. Svež uvoz šele po vaji. |
| Javna analitika junakov, ekip, igralcev, turnirjev (#22, #56, #169–173) | API vrne metrike. Vercel javne tabele in strani z grafi, SQL primerjava in en filter dejansko preizkušeni. | PASS | Pokaži pripravljene tri primere. Pri interpretaciji loči skupni in turnirski scope. |
| Osebna analitika, match history, Hero Mastery, trendi in primerjava (#33, #161, #163–167) | Lokalni UI in testi servisov/controllerjev, v novejšem repozitoriju dodatne izvedbe. Živ zaščiten tok blokiran na prijavi. | PARTIAL | Pokaži javno zgodovino in hero statistiko. Osebni in Compare prikaz sta pogojna. |
| Admin audit in admin refresh (#26, #55, #58, #179) | Admin API, audit stran in testi. Stran brez seje preusmeri. | NOT TESTED | Ne potrebuješ admin računa za osnovni operativni demo. |
| In-app outbox (#57, #156, #175) | Dogodki, endpointi in testi. Pregledana tabela ima 0 vrstic, dostava in retry na cilju nepreverjena. | PARTIAL | Dodatno. Demo zajema obvestilo le po preverjenem dogodku. |
| Email/Discord (#25, #176) | Placeholder providerja in odprt ločen issue. | NOT IMPLEMENTED | Dodatno, lahko ostane za prihodnost. |
| Draft Simulation (#34) | Interaktivni izbor junakov in čiščenje potrjena. Zanesljiv produkcijski rezultat in kvaliteta modela nepreverjena. | PARTIAL | Dodatno, zunaj jedra zagovora. |
| Javne podrobnosti igre, ekipe in igralca (#177) | Vercel je dejansko prikazal stran igre, Team Spirit in javni profil Larl prek povezave. | PASS | Odprt issue še vsebuje acceptance merila glede vseh privacy poti. |
| Backup/restore, polni CD in release (#30, #186, #187) | Delujoča deploymenta in CI. Ponovljiv restore, deployment traceability ter produkcijski release gate brez dokaza. | PARTIAL | Za zagovor zadostuje točno določen in pregledan demo release. |

Starejši roadmap #13, #17 in #25 je treba brati skupaj z novejšo pogodbo vlog in outboxa. Wide-scope sodniška raven, samodejna zunanja obvestila in sprotne posodobitve vseh pogledov niso dokazani del jedra. Formalne komisijske zahteve, ki bi odstopale od dokumentov in Issues, niso bile posredovane.


## D. Rezultati tehničnih preverjanj

### Backend, frontend in Cypress

| Preverjanje | Rezultat | Okolje |
| --- | --- | --- |
| `backend/mvnw.cmd -B clean verify -Dspring.profiles.active=test` | `BUILD SUCCESS`. 605 evidentiranih, **549 opravljenih, 0 neuspešnih, 0 napak, 56 preskočenih**. Zgrajen Spring Boot JAR. | Lokalni `219ed4b`, Windows in Java 21. Okoljska `SUPABASE_DB_URL` odstranjena za testni proces, Flyway izklopljen. |
| PostgreSQL integration in migracijski smoke v CI | Faza `Run Postgres integration tests` uspešna v CI za združeni `main` in backend workflow za oddaljeni `development`. Lokalnih 56 preskokov ne štejem kot praktično opravljene teste. | [Main CI](https://github.com/DotaOps/DotaOps/actions/runs/47665910198) · [Development CI](https://github.com/DotaOps/DotaOps/actions/runs/47665585696) |
| `npm ci`, `npm run lint`, `npm run typecheck` | Namestitev uspešna. Lint 0 napak, 5 opozoril o neuporabljenih simbolih v `tournament-data.ts`. Typecheck uspešen. | Lokalni `219ed4b`, Node 24.15, npm 11.14. CI uporablja Node 20. |
| `npm run build` | Uspešno, Next.js 16.2.6. Next prepozna Proxy in zgradi statične oziroma dinamične App Router strani. Samostojnega unit ali component testa frontend `package.json` ne definira. | Lokalni `219ed4b`. [Frontend CI na main](https://github.com/DotaOps/DotaOps/actions/runs/47665910171) |
| `npm run start -- --hostname 127.0.0.1 --port 33197` | Zgrajeni frontend pripravljen v 784 ms. Lokalni `GET /login` vrne 200 in pravi naslov. Revizijski proces se po testu ustavi. | Lokalni `219ed4b`, brez povezovanja lokalnega backenda z bazo. |
| Cypress 15.16, javni in protected specs v Electronu | **4 opravljeni, 0 neuspešnih**. En javni smoke in trije preverjeni guest guardi. | `npm run e2e -- --browser electron --spec cypress/e2e/public.cy.ts,cypress/e2e/protected-routes.cy.ts --config baseUrl=<Vercel>`. |
| Cypress 15.16, celoten Chrome poskus | Prijavni spec za playerja pade na manjkajočem gumbu `Skip`. Chrome runner pri naslednjem specu izpiše `* is not a valid URL`. Rezultat prijave je bil neodvisno preverjen s Playwrightom. | `npm run e2e -- --browser chrome --config baseUrl=<Vercel>`. Lokalni testi kažejo na novejši deploy. |
| Sonar | Na lokalnem SHA GitHub kaže neuspešen SonarCloud check. Na oddaljenem `main` je SonarQube job zelen, posamezni scan korak pa preskočen. | [SonarCloud za 219ed4b](https://github.com/DotaOps/DotaOps/runs/95414063352) · [SonarQube za main](https://github.com/DotaOps/DotaOps/actions/runs/47665910216) |

Lokalno so pregledane testne skupine za avtentikacijo, validacijo in controllerje, turnirske vloge, ustvarjanje turnirjev, prijave in skupine, scheduling in result validacijo, roster, analitiko, OpenDota, Storage, audit ter outbox. Testi z `SUPABASE_DB_URL` pokrivajo med drugim Flyway, realen SQL, funkcije RLS, lastništvo, skupine/standings, bracket in match repository. Za ta pregled je njihov praktični dokaz novejši CI. [Backend CI konfiguracija](../.github/workflows/backend-ci.yml) · [Frontend skripte](../frontend/package.json)

### Frontend poti, interakcije, odzivnost in napake

- Lokalni `next build` je naštel `/`, `/login`, `/register`, `/profile`, `/dashboard`, `/ekipe`, `/organizator`, `/analitika`, `/admin/audit`, `/portal-entry`, `/turnirji`, `/turnirji/[slug]`, `/draft-simulation` ter strežniški poti `/api/draft-simulation/heroes` in `/api/draft-simulation/predict`. Objavljeni build dodatno uporablja `/stats` ter podstrani za igre, ekipe, igralce in junake.
- Playwright/Chrome je odprl vse naštete uporabniške lokalne poti na Vercelu, zaščitene kot gost, plus nove javne poti. Javni prihodi na `/dashboard`, `/ekipe`, `/profile`, `/organizator`, `/analitika`, `/admin/audit` in `/portal-entry` so pristali na `/login`.
- Na `/stats` se je naložilo 50 vrstic. Izbor The International 2026 je zapisal `tournamentId` v URL in se ob reloadu ohranil. Delovale so neposredne povezave do junaka Hoodwink, ekipe Team Spirit, igralca Larl in do iger `8960991322` ter `8944611964`. Prikazana igra vključuje draft, scoreboard, timeline in laning. Za javni neobstoječ game URL je rezultat 404.
- Na Vercelu so bile vidne oznake zaključenega turnirja in povezave G1–G3. Klik zavihka Bracket na BLAST SLAM IX in The International 2026 pokaže razporejene playoff runde in rezultate. Vseh 854 slotov v replayu je tipa manual, povezav na rezultat prejšnje tekme je 0. Zgodovinski prikaz zato potrdi javno branje, operativno napredovanje pa zahteva drug scenarij.
- Na ozkem viewportu 390 × 844 so imeli `/`, `/turnirji`, `/login`, `/draft-simulation`, `/stats`, podrobnosti igre in podrobnosti turnirja izmerjeno širino dokumenta 390 px. To je osnovni pregled horizontalnega overflowa. Tipkovnična dostopnost, vsi kontrolniki, animacije in prehodna loading stanja niso bili sistematično preverjeni.
- Pri domači strani in katalogu so bile neuspešne zunanje slike z `net::ERR_BLOCKED_BY_RESPONSE.NotSameOrigin` iz `static.gosugamers.net`. Na domači strani je brskalnik beležil še splošen konzolni 404 pri viru. Na novih pregledanih stat straneh ni bilo opaženih JS izjem ali neuspešnih zahtevanih podatkovnih GET. Neobstoječ turnir je sprožil generično JS napako in stran »This page couldn’t load«.
- Predlagani draft je sprejel 5/5 izbir za obe ekipi in `Clear` je vrnil prazno stanje. V zajetem scenariju ni bil potrjen HTTP odgovor napovedi ali prikazan odstotek. Pri praznem obrazcu za registracijo je brskalnik označil pet obveznih polj. Poskus ni ustvaril POST zahteve. V zasebnih pogledih niso bili potrjeni validacijski feedback, uspeh uploadov, filter, empty stanja ali refresh.

### Backend HTTP, performance in deployment

| Javni HTTP na Renderju | Odziv | Posamezna meritev |
| --- | --- | ---: |
| `GET /api/health` | 200, `ok` | 535 ms |
| `GET /actuator/health` | 200, `UP`, skupini liveness in readiness | 200 ms |
| `GET /api/public/tournaments` | 200, `items` in `page` | 429 ms |
| Javni analytics players, teams, heroes, tournaments | 200, vsaka od štirih poizvedb `limit=3` vrne tri vrstice | 307–548 ms |
| `GET /api/public/games?limit=1` | 200, `items` in `page` | 425 ms |
| `GET /api/me/profile` brez seje | 401 | 296 ms |
| Javni analytics GET z Vercel `Origin` | `Access-Control-Allow-Origin` se ujema z aplikacijo | ena zahteva |

Meritve so enkratne, sekvenčne, z delovne postaje proti objavljenemu okolju. V Playwrightu je javni katalog prišel do DOM v 309 ms, stats v 1.081 ms in detajl igre TI v 1.121 ms. Prvi samostojni HTTP do domače Vercel strani je trajal 5.520 ms, poznejša brskalniška meritev 1.073 ms. Meritve ne določajo prometa, p95 ali vzroka razlike. Bralni `EXPLAIN (ANALYZE, BUFFERS)` za neodvisni hero agregat nad 9.050 vrsticami je vrnil 126 grup. Načrtovanje 5,198 ms in izvajanje 32,787 ms, brez fizičnih shared readov pri tem poskusu. Obremenitvenih testov in restartov objavljenih storitev ni bilo. Iz vozlišč v lokalnem `PublicTournamentRepository` je smiseln ciljni query-count test za sezname in skupine, ko se ureja #168. Iz te revizije ni dokaza o produkcijskem N+1, ki bi preprečeval predstavitev. [Vercel](https://dotaops-frontend.vercel.app/) · [Render health](https://dotaops.onrender.com/api/health)

`docker compose config --quiet` uspe. Compose definira frontend in backend z zunanjo DB konfiguracijo. Pregledana Dockerfile sta večstopenjska. Javne Next vrednosti se vgradijo med buildom. Če se uporabi privzeti `NEXT_PUBLIC_API_URL` na oddaljenem hostu, brskalnik kliče svoj localhost. Zato so kanonični URL-ji pogoj za ponovljiv deployment. Docker slik za ta pregled nisem gradil in z njima nisem zaganjal aplikacije. Dokaz o runtimeu sta delujoči objavljeni plasti. [Compose](../docker-compose.yml) · [Frontend Dockerfile](../frontend/Dockerfile) · [Backend Dockerfile](../backend/Dockerfile)

### PostgreSQL, Supabase Auth in Storage

Pregled skozi Supabase SQL konektor v transakcijah `BEGIN READ ONLY`. Katalog je pokazal **32 javnih tabel, 32 PK, 68 FK, 29 UNIQUE, 111 CHECK, 174 indeksov in 82 RLS politik** v javni shemi. Nobena javna navadna tabela iz popisa nima izklopljenega RLS. Flyway ima zaporedje V1–V43 s 43 uspešnimi vpisi in brez zapisanega neuspeha. To je pregled zgodovine. Sveže Flyway validacije lokalnega V36 proti V43 ali nadgradnje oddaljene baze nisem zagnal.

| Domenski sklop | Popis |
| --- | --- |
| Identiteta in ekipe | `profiles`, `profile_external_accounts`, `teams`, `team_members`, `team_manual_players`, `team_invitations`, `team_join_requests`. 163 Auth uporabnikov ima poslovni profil. Dodatni poslovni profil je brez Auth povezave. 163 PLAYER, 1 ADMIN in 0 ORGANIZER. |
| Turnirji | `tournaments`, `tournament_staff`, `tournament_registrations`, `tournament_registration_members`, `tournament_groups`, `tournament_group_teams`, `matches`, `match_slots`, `match_advancement_audit_logs`. 8 staff zapisov, 8 javnih zaključnih turnirjev, 121 approved, 0 check-in timestampov in 854 slotov. |
| Uvoz, reference in statistika | `match_imports`, `match_import_events`, `match_games`, `match_players`, `match_game_draft`, `match_game_kills`, `match_game_objectives`, `match_game_teamfights`, `match_player_timelines`, `heroes`, `abilities`, `items`, `patches`. 905 ready uvozov iz OpenDota in 2.715 dogodkov. |
| Operativne in meta | `notification_outbox`, `audit_log`, `flyway_schema_history`. Outbox je prazen. |
| Storage | `dotaops-images`, `avatars`, `team-assets` so javni bucketi, v pregledanem projektu brez objektov. Prisotnost policyjev in Storage helperjev je dokazana. Upload in confirm sta brez živega zapisa. |

V vzorcu ni podvojenega `dota_match_id` ali para `match_game_id + player_slot`, osirotele player vrstice s FK na igro, manjkajočega heroja, profila, izida, GPM ali XPM. Ni profila z več aktivnimi ekipami. Za vseh 427 serij se število naloženih iger ujema s `score_a + score_b`. Obstaja 300 skupinsko označenih tekem, vse brez `group_id`. To je omejitev replay predstavitve skupin. Iz nič osirotjih vrstic v izbranem spoju ne sledi, da so vsi poslovni scenariji pokriti.

### Neodvisen izračun analitike

Poizvedba je povezala `match_players → match_games → matches → tournaments` in `heroes`. Upoštevala je javne zaključene turnirje, `ready` igre in znane izide. Za vsako skupino je izračunala `count(*)`, zmage, `100 × wins / games`, `(sum(kills) + sum(assists)) / greatest(1, sum(deaths))`, `avg(gold_per_min)` in `avg(xp_per_min)`. Rezultat je primerjan z enakim **turnirskim** scopeom v javnem hero API. Razlika med skupnim in turnirskim grainom je pomembna za interpretacijo tabele.

| Vzorec | Igre | Zmage | Win rate | KDA | GPM | XPM | SQL = API |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Hoodwink, DreamLeague Season 29 | 89 | 46 | 51,69 % | 2,94 | 350,52 | 529,48 | Da |
| Rubick, DreamLeague Season 29 | 79 | 31 | 39,24 % | 2,69 | 355,92 | 511,41 | Da |
| Mirana, The International 2026 | 73 | 34 | 46,58 % | 3,33 | 371,30 | 533,53 | Da |

Skupni Hoodwink v SQL ima 404 iger in 184 zmag, torej 45,54 %. Točno ti vrednosti sta bili prikazani v objavljeni aplikaciji. Preverjanje treh vrstic ne potrdi vseh razrezov, trendov, percentile kohort, teammate zgodovine ali win probability modela. [Javna hero stran](https://dotaops-frontend.vercel.app/stats/heroes/hoodwink) · [Render hero API](https://dotaops.onrender.com/api/public/analytics/heroes?limit=3)

### OpenDota in robustnost uvoza

Omejen javni smoke zahteve za tekmo `7894561230` je dal 200 in 10 igralcev ter trajanje. Endpoint `/heroes` je vrnil katalog. Obstoječi backend testi so pokrili 429 in `Retry-After`, timeout, 5xx, neveljaven JSON, manjkajoč account in normalizacijo desetih vrstic. Repo uporablja stabilne identitete `dota_match_id`, `dota_hero_id` in slot igralca. Primerjava baze in API zgoraj potrjuje porabo že normaliziranih podatkov. Sveže uvožene tekme, zahtevka za retry, refresh materializiranih pogledov, worker restart in napake zunanjega API-ja na deployu niso bili sproženi. [OpenDota match](https://api.opendota.com/api/matches/7894561230) · [OpenDota heroes](https://api.opendota.com/api/heroes) · [OpenDotaClient](../backend/src/main/java/si/um/feri/dotaops/backend/opendota/service/OpenDotaClient.java#L210)

### Varnostna preverjanja

- Pozitivni in negativni dokazi so omejeni na pregled kode, varnostne regresijske teste v obstoječem suiteu, katalog privilegijev, navaden anonimen dostop ter prijavo z dokumentiranima demo računoma. Za `#143` sta ločeno preverjena table-level DML in column-level `INSERT/UPDATE`. Poslovni DML je odvzet tudi v pregledanem oddaljenem katalogu. Destruktivnih ali obhodnih zahtev v Supabase Data API ni bilo.
- `#144` ima V36, Spring service scoping in `RoleCapabilityPolicyIntegrationTest`. Neposredne realne seje dveh organizatorjev, cross-object operacije, zaščiten dostop admina in navpična eskalacija v cilju so nepreverjeni. Osebnih podatkov iz javno grantanih stolpcev nisem vračal v izpis. Preverjene so bile definicije policyjev in efektivne pravice.
- Pregledana sta bean validacija in parameter binding ključnih JDBC poizvedb. Obstoječi MVC testi pokrivajo neveljavne in manjkajoče tokene, vloge in mapiranje napak. Nekaj običajnih 401/400 odzivov ni vsebovalo stack tracea za uporabnika. Aktivnih SQL injection ali XSS poskusov ni bilo. Pregled ni potrditev celotne površine.
- Ignoriranje `.env` in `frontend/.env.local` je potrjeno. Omejen pregled lokalno dostopne Git zgodovine z `git log -G --no-textconv --name-only` je preveril znane oblike privatnih ključev, GitHub tokenov, Supabase secret ter OpenAI/AWS ključev. Izpis je omejen na poti in ni našel ujemanja. To ne potrjuje odsotnosti generičnih gesel, JWT-jev drugih oblik, oddaljenih deployment skrivnosti ali trenutnih nastavitev `service_role`. README vsebuje javno dokumentirano demo poverilnico, zato sme pripadati samo namenskim nizko privilegiranim demo računom v izoliranem okolju.
- `npm audit --omit=dev` na lokalnem lockfileu vrne 7 produkcijskih paketov z zaznavami, 1 critical, 5 high in 1 moderate. `npm ci` je pri celotnem grafu poročal 23 zaznav z dev odvisnostmi. Novejši `main` ima še vedno neposreden `next` 16.2.6. Trenutni javni deploy ni potrjen z natančnim SHA, zato zaznave niso dokaz dejanske izrabe ali dosegljivosti vseh runtime poti. [Next.js proxy advisory](https://github.com/advisories/GHSA-6gpp-xcg3-4w24) · [#148](https://github.com/DotaOps/DotaOps/issues/148)


### Dopolnitev CI in pregleda odvisnosti

Ločen Cypress Electron zagon organizer speca je ponovil manjkajoč gumb `Skip`. Skupni rezultat po posameznih testnih primerih je **4 uspešni, 2 neuspešna**. Oba nedelujoča Cypress koraka se ustavita pred uspešnim login dokazom, medtem ko namenski Playwright preverjanji prideta do Auth in dobita 400. Na združenem `main` je poleg backend/frontend Actions uspešen tudi ločen [SonarCloud check](https://github.com/DotaOps/DotaOps/runs/146134110073). Zelen SonarCloud check in preskočen SonarQube scan sta različna rezultata.

Za backend je `.\mvnw.cmd -B dependency:list -DincludeScope=runtime` razrešil runtime koordinate. OSV `querybatch` je vrnil rezultat za vseh **107 koordinat**, zaznave pri **16 paketih**, med njimi Tomcat 11.0.21, Spring MVC 7.0.7, Jackson, PostgreSQL JDBC in Logback. Dve vzorčni GHSA opozorili sta preverjeni proti ranljivim območjem. Reachability posamezne zaznave in dejanske verzije na Renderju ostajata odprti. [OSV](https://osv.dev/) · [Tomcat GHSA](https://github.com/advisories/GHSA-5m62-pw8w-7w9f) · [Spring MVC GHSA](https://github.com/advisories/GHSA-3chg-m5w7-qfv5)

## E. Ugotovljene težave po prioriteti

»Potrjeno« opisuje opaženo vedenje, katalog ali neposreden rezultat orodja. »Tveganje« opisuje utemeljeno možnost, ki je ta pregled ni reproduciral. Pri varnostnih ugotovitvah so ponovljiva preverjanja usmerjena v katalog, odvisnosti in obrambne regresijske teste.

### P0 – Blokiran prijavljeni demo

**P0-1 · Dokumentirana player in organizer prijava na Vercelu ne delujeta. Potrjeno.**

- **Lokacija in dokaz** [README, demo logini](../README.md#demo-logini), [seed navodila](backend-demo-seed.md#demo-login-racuni) in [login UI](../frontend/src/app/login/page.tsx#L1). V čisti brskalniški seji obišči `/login` in uporabi dokumentirani račun. PLAYER in ORGANIZER oba ostaneta na `/login`; Supabase Auth obakrat vrne 400. Isti Auth projekt ima 0 od 31 dokumentiranih demo računov in 0 profilov z vlogo ORGANIZER. Javni replay je drug nabor podatkov.
- **Pričakovano in vpliv** Namenski račun odpre pravi workspace in ima podatke za svojo vlogo. Dokler ni take prijave, v živo odpadejo My Team, prijava ekipe, organizer odobritev, vnos rezultata in osebna analitika.
- **Minimalni popravek** Na odobrenem izoliranem Supabase demo okolju uskladi Vercel/Render Auth, vzpostavi ali identificiraj enega PLAYER kapetana in enega ORGANIZER z lastnim turnirjem. Pripravi še drugi roster in en turnir s primernim stanjem. Ohranitev javnega replaya omogoča takojšen prikaz analitike. Za demonstracijo vloge uporabi ORGANIZER, ne globalnega ADMIN.
- **Zahtevnost in odvisnost** 0,5–1,5 osebodneva. Lastnik Supabase Auth, ločeni demo podatki in točno določena revizija deploya.
- **Sprejem** V dveh ločenih svežih sejah uspešno odpri zaščiteni strani, potrditev vloge in odjavo. Na odobrenem testnem turnirju od izvedljive prijave do javnega rezultata prehodi scenarij iz G. Oba računa vpiši v demo navodila brez poverilnic.

### P1 – Nujno pred celotnim zagovorom

**P1-1 · Preširok profilni SELECT in privilegiji zasebnih funkcij. Potrjeno v DB katalogu.**

- **Lokacija in dokaz** [V2, public profiles policy](../backend/src/main/resources/db/migration/V2__professional_tournament_database.sql#L1291), [V24, refresh](../backend/src/main/resources/db/migration/V24__public_analytics_endpoints.sql#L1), [V34](../backend/src/main/resources/db/migration/V34__grant_storage_helper_access.sql#L1). Bralni pregled `pg_policies`, `has_table_privilege`, `has_column_privilege`, `has_schema_privilege` in `has_function_privilege` pokaže profilno SELECT politiko z `USING true`, table-level SELECT za anon/auth in dostop do gaming identifikatorjev. `authenticated` ima USAGE na `private` in EXECUTE na 18 SECURITY DEFINER funkcijah v njej, tudi analytics refresh. V41 je anon SELECT nad analitičnimi pogledi zaprl.
- **Pričakovano in vpliv** Javni podatki so omejeni na dogovorjena profilna polja. Service/trigger in Storage helperji imajo ločene minimalne pravice. Trenutna profilna pravica je širša od pogodbe #145. Funkcijski ACL predstavlja dodaten vpliv v DB kontekstu. Izpostavljenost zasebne sheme prek PostgREST RPC ni potrjena.
- **Minimalni popravek** Verzijska migracija za izrecen allowlist javnih profilnih polj oziroma varen view/DTO, odstranitev širših grantov in izrecni funkcijski `EXECUTE` po vlogah. Ohrani ozka Storage pomočnika ter potrebne service/trigger klice. Pred deployem odobritev za migracijo.
- **Zahtevnost in odvisnost** 0,5–1 dan, nato 0,5 dneva za DB/pogodbene regresije glede na V40/V41.
- **Sprejem** Bralni katalog potrdi ožanje in pozitivni privzeti UI/Audit/Storage tokovi ostanejo funkcionalni v izoliranem okolju. [#145](https://github.com/DotaOps/DotaOps/issues/145) · [Supabase RLS in granti](https://supabase.com/docs/guides/database/postgres/row-level-security)

**P1-2 · Produkcijske odvisnosti imajo neobravnavane varnostne zaznave. Potrjeni ranljivi razponi, produktna dosegljivost odprta.**

- **Lokacija in dokaz** [Frontend manifest](../frontend/package.json#L13), [backend BOM](../backend/pom.xml#L6). Ponovi `npm audit --omit=dev` na istem lockfileu ter OSV nad razrešenim Maven grafom. Rezultat je 1 critical in 5 high npm paketnih zaznav ter 16 Maven paketov z advisoryji. Posebej preveri Next, Tomcat in Spring ob točnem deploy artefaktu.
- **Pričakovano in vpliv** Release uporablja podprte popravljene verzije in ima zapis o dosegljivosti preostalih high/critical zaznav. Izpostavljen javni frontend/API povečata pomembnost preverjanja. Zaznava v grafu sama še ne dokazuje konkretnega produkcijskega napada.
- **Minimalni popravek** Usklajena Next posodobitev in kompatibilen Spring Boot BOM oziroma ciljna podprta popravljena verzija. Ponovi oba skena in preveri zlasti login, Proxy in obe health poti. Brez avtomatske nekontrolirane major nadgradnje.
- **Zahtevnost in odvisnost** 0,5–1,5 dneva glede na kompatibilnost. Potrebuje isto revizijo aplikacije in konfiguracijo, ki bo demonstrirana.
- **Sprejem** Ni neobravnavanih dosegljivih critical/high. Zeleni build, testi in browser smoke na kandidatu. [#148](https://github.com/DotaOps/DotaOps/issues/148) · [Next.js](https://github.com/advisories/GHSA-6gpp-xcg3-4w24) · [Tomcat](https://github.com/advisories/GHSA-5m62-pw8w-7w9f)

**P1-3 · Kandidat za zagovor nima enoznačne revizije med checkoutom, deployem, bazo in smoke testi. Potrjeno.**

- **Lokacija in dokaz** [Release baseline](release-baseline.md#3-trenutno-stanje-vej), [README](../README.md#quick-start), [Cypress auth spec](../frontend/cypress/e2e/auth-smoke.cy.ts#L6) in [organizer spec](../frontend/cypress/e2e/organizer-smoke.cy.ts#L6). Ponovi `git rev-parse HEAD`, primerjavo prek GitHuba, popis Vercel navigacije in Flyway zgodovine. Lokalni V36 nima `/stats`, deploy ima `/stats`, pregledani Supabase je na V43. Cypress oba login speca čakata na gumb `Skip`, ki ga aktualni UI ne prikaže.
- **Pričakovano in vpliv** En kandidatski SHA in ujemajoči se DB, API, UI ter CI dokazi. Sicer lahko reproducibilen lokalni zagon demonstrira starejši produkt, zeleni testi pa merijo drugo revizijo od Vercela.
- **Minimalni popravek** Zapiši git SHA za Render in Vercel, vezan Supabase projekt in Flyway verzijo. Kandidata preveri na istem SHA, Cypress naj čaka na viden post-login element s pravilno vlogo. Posodobi README in demo runbook z aktualnimi koraki.
- **Zahtevnost in odvisnost** 0,25–0,75 dneva. Potrebna dostopa do deployment metapodatkov in demo računa iz P0-1.
- **Sprejem** Obe javni in obe auth Cypress specifikaciji uspešni na zapisani konfiguraciji. Odgovorna oseba lahko iz istega repo SHA obnovi ali prepozna kandidata. [PR #139](https://github.com/DotaOps/DotaOps/pull/139)

**P1-4 · Steam seja, odjava in CSRF imajo nerešeno varnostno vrzel v kodi. Statično tveganje.**

- **Lokacija in dokaz** [SecurityConfig](../backend/src/main/java/si/um/feri/dotaops/backend/config/SecurityConfig.java#L45), [frontend odjava](../frontend/src/lib/auth.ts#L498), [model vlog G-12](security-and-role-model.md#15-known-gaps). Lokalni logout najprej obravnava Supabase, strežniška Steam seja je ločen cookie tok, CSRF je globalno izklopljen. Ponašanje pregledanega deploya v veljavni Steam seji ni praktično potrjeno. V vidnem prijavnem zaslonu ni bilo Steam gumba.
- **Pričakovano in vpliv** Enotna odjava konča oba kanala seje, cookie write ima preverjeno zaščito, zaščitena konfiguracija pa jasno odpove pri manjkajočih produkcijskih nastavitvah. Pomembno, če se v zaključni kandidat vključi Steam.
- **Minimalni popravek** Poveži oba logout koraka in uskladi varne cookie/origin nastavitve za podprta okolja. Do preverbe izvedi zagovor z namensko email sejo, če je to sprejemljiv obseg.
- **Zahtevnost in odvisnost** 0,5–1 dan, odvisno od deploy originov in dostopa do namenske Steam seje.
- **Sprejem** Integracijski dokaz odjave obeh kanalov in zaščite cookie-mutacij. [#147](https://github.com/DotaOps/DotaOps/issues/147)

### P2 – Priporočljivo pred zagovorom

| Ugotovitev | Dokaz in preverjanje | Pričakovano, vpliv in minimalna rešitev |
| --- | --- | --- |
| **P2-1 · Preostali `TRUNCATE` granti po #143. Potrjeno v katalogu.** | V35 odvzema `INSERT/UPDATE/DELETE`. Preverjanje efektivnih pravic ločeno pokaže `TRUNCATE` pri 23 relacijah za anon in 25 za authenticated. Neposredna SQL dostopnost uporabnikom ni dokazana. [V35](../backend/src/main/resources/db/migration/V35__restrict_direct_business_writes.sql#L31) | Browser vloge naj imajo minimalne privilegije. Odvzemi neupravičene grante v isti odobreni spremembi kot P1-1, dodaj grant assertions. Ocena 1–2 h ob #145. Sprejem je katalog brez odvečnih grantov in nespremenjen obstoječi produktni tok. |
| **P2-2 · Hosted replay ne napolni operativnih skupin in odprtih registracij. Potrjeno.** | Bralni SQL `count(*)` vrne 0 skupin, 300 imenovanih skupinskih tekem brez `group_id`, 0 aktivnih turnirjev in 0 check-in timestampov. Primer strani BLAST SLAM IX prikazuje zaključene serije. [Hosted demo](https://github.com/DotaOps/DotaOps/blob/f11611f/docs/hosted-demo.md) | Predstavitev igre in rezultata je možna. Za skupinsko lestvico, čakanje na prijavo in napredovanje pripravi majhen namenski scenarij. Ocena 2–4 h po P0-1. Sprejem je uskladitev prikazane lestvice, rezultata in naslednjega match slota. |
| **P2-3 · Neobstoječ turnir pade v generično napako. Potrjeno na Vercelu.** | Odpri `/turnirji/no-such-audit-tournament`. HTTP 200, »This page couldn’t load« in JS Error. `/stats/matches/1` vrne 404. [Turnirska stran iz checkouta](../frontend/src/app/turnirji/[slug]/page.tsx#L33) | Ob benignem neobstoječem URL-ju uporabi App Router not-found, ločeno obravnavaj nedosegljiv backend. Ocena 1–2 h. Ponovi neposreden URL in normalen turnir na istem deployu. |
| **P2-4 · Oddaljene naslovnice turnirjev odpovedo. Potrjeno v Chrome.** | `/` in `/turnirji` izpišeta `ERR_BLOCKED_BY_RESPONSE.NotSameOrigin` pri GosuGamers. Kartice brez slike ostanejo uporabne. [Tournament data](../frontend/src/lib/tournament-data.ts#L161) | Stabilen lokalni fallback ali dovoljena Storage slika. Ocena 1–3 h glede na pravice do uporabe slik. Sprejem je čist network za slike in čitljiv naslov v mobilnem seznamu. |
| **P2-5 · Sočasni prehodi, maxTeams in članstvo so pretežno domenske kontrole. Statično tveganje.** | Odobritev bere count, preden zapiše spremembo. Match in bracket servisa bereta stanje pred prehodom. V19 vsebuje advancement zaščite, kar ne potrdi atomskosti vseh tokov. Primeri #150–153 zahtevajo ciljna testiranja. [Prijava](../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/TournamentRegistrationService.java#L315) · [Match transitions](../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/MatchManagementService.java#L106) · [Bracket](../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/TournamentBracketService.java#L65) | V izoliranem testu dva sočasna approvala pri zadnjem mestu in dva prehoda iste tekme. Ob dokazani kršitvi naredi ozek atomic/lock popravek in zaščiti aktivno članstvo z DB invariantom. Za glavni demo uporabljaj zaporedne korake. Ocena 0,5 dneva za ciljni test, popravek odvisen od izida. |
| **P2-6 · Storage in notification outbox še nimata celotnega operativnega dokaza. Delno statično.** | Tri prazne javne buckete, prazen outbox, mešanica legacy/signed uploadov in placeholder zunanjih kanalov. Service testi ne dokazujejo oddaljene dostave. [Storage navodila](backend-storage-upload-api.md) · [Model vlog G-14](security-and-role-model.md#15-known-gaps) | Na demo kandidatu preveri en podprt upload in in-app dogodek, če ju kažeš. Za produkcijo zapri commit/confirm in retry vrzeli po #156/#180. Ocena 2–4 h za vajo in dokaz, širši poseg ločeno. |
| **P2-7 · Razvojna predstavitev vsebuje zavajajočo telemetrijo in nepotrjeno napoved. Opazovano.** | `/login` kot gost prikaže »LATENCY: 24MS«, čeprav gre za statičen copy na predstavitvenem zaslonu. V Draft Simulation se izbire spremenijo, uspešen prediction pa v pregledu ni bil zajet. [Login copy](../frontend/src/components/auth/login-form.tsx#L157) · [Draft route](../frontend/src/app/draft-simulation/page.tsx#L1) · [#34](https://github.com/DotaOps/DotaOps/issues/34) | Odstrani statične operativne trditve ali jih prikaži le ob meritvi. Napoved lahko ostane zunaj demota. Ocena 1–2 h za copy/test, model zunaj zaključka. Sprejem je pregled prikaza z dejanskim odgovorom oziroma jasnim empty/error stanjem. |

### P3 – Prihodnji razvoj

| Ugotovitev | Dokaz in vpliv | Minimalni naslednji korak |
| --- | --- | --- |
| **P3-1 · Preostali API duplikati, lint ostanki in dokumentacijsko staranje.** | Pet opozoril v `tournament-data.ts` in obstoječa konsolidacijska #154/#182. Aktualni README lokalnega SHA večkrat opisuje različne generacije dela. | Odstrani dokazano mrtve simbole, praktično uskladi endpoint inventar in preveri linke. Zahtevnost nekaj ur, odvisno od trenutne veje. Sprejem sta čist lint in en kanoničen API primer na tok. |
| **P3-2 · Širši release in testni dodatki.** | #28, #30, #168, #176, #179, #184, #186 in #187 ostajajo odprti. Obstoječi runtime zadostuje za sedanji javni obseg. | Dodatni providerji, celotna admin konzola, benchmark query budget, backup/restore vaja, observability in dokončni production release imajo ločen cilj. Ocene šele po zamrznitvi obsega. |


## F. GitHub Issues in stanje razvoja

GitHub API vrne **114 issues**, od tega **37 odprtih, 65 zaprtih kot completed in 12 zaprtih kot duplicate**. Project Board ni bil dostopen, ker GitHub CLI nima `read:project`. Zato ni preverjena razporeditev po stolpcih ali njihove odvisnosti na tabli. Issues, telesa meril, stanje CI in PR #139 so bili dostopni. Časovnica po iteracijah je iz repozitorijskih poročil. [Odprte naloge](https://github.com/DotaOps/DotaOps/issues?q=is%3Aissue+is%3Aopen) · [Zaprte naloge](https://github.com/DotaOps/DotaOps/issues?q=is%3Aissue+is%3Aclosed)

| Razred | Issues in merila | Revizijski sklep |
| --- | --- | --- |
| **Nujno** | [#185](https://github.com/DotaOps/DotaOps/issues/185), determinističen demo in jasna navodila | Javni replay je prisoten. Aktualni player/organizer login in aktivni operativni scenarij nista pripravljena. P0-1. |
| **Nujno** | [#145](https://github.com/DotaOps/DotaOps/issues/145), minimalni javni podatki, življenjski cikel, funkcijski ACL | Delno implementirano. V40/V41 na cilju in zaprti view granti, preostala profile SELECT/RLS in private EXECUTE potrjena. Za draft in private fixture manjka praktičen dokaz. P1-1. |
| **Nujno** | [#148](https://github.com/DotaOps/DotaOps/issues/148), čist audit frontend/backend in zeleni testi | Zaznave v npm in Maven, zato merilo pregleda še ni doseženo. P1-2. |
| **Nujno, če se uporablja Steam** | [#147](https://github.com/DotaOps/DotaOps/issues/147), skupna odjava, CSRF, trusted proxy in limiter | Lokalni logout/cookie pogodbi sta ločeni. Steam prijava ni potrjena. P1-4. |
| **Priporočljivo** | #149 in #183 za scope in regresije. #150–153 za approval capacity, nasprotujoče transitione, konkurenten bracket ter eno aktivno ekipo. | Obstoječi testni sloji in zaščite v kodi. Dokaz za naštete tekmovalne primere ni zadosten. Osredotoči se na merila, ki jih bo demonstriral organizer. P2-5. |
| **Priporočljivo** | #28, #32, #154, #181 in #182 za E2E, dokumentacijo, kanonične pogodbe, UI stanja in placeholderje | Dve javni Cypress specifikaciji zeleni, dva login testa neveljavna za novejši UI. Nekateri duplikati in not-found/fallback vprašanja potrjeni. P1-3, P2-3, P2-7. |
| **Priporočljivo pod pogojem prikaza** | #155, #156, #175, #178 in #180 za audit, atomski outbox, inbox, roster in verifikacijo Storage | Osnove API in DB obstajajo. Zaključek acceptance kriterijev, retry in živo urejanje niso preverjeni. Outbox/Storage sta brez primerov za demo. |
| **Že implementirano** | #140–142, vloge, release strategija, analytics grain in scope | Dokumentirane pogodbe obstajajo. #141 je zgodovinsko pravilen snapshot, njegova navedba odprtega PR #139 je danes zastarela. |
| **Že implementirano, preostanek pri utrditvi** | [#143](https://github.com/DotaOps/DotaOps/issues/143), brez direct row DML, backend write, brez frontend business fallbackov | V35, GitHub diff in lokalna dokumentacija kažejo odstranitev fallbackov, `DatabasePolicyIntegrationTest` vključuje efektivne poslovne pravice. Oddaljeni katalog potrdi odvzem vrstičnega DML. Backend-only write regresija proti trenutnemu demu ostaja za vajo. Nadgradnja preostalih `TRUNCATE` grantov P2-1. |
| **Že implementirano, potreben role smoke** | [#144](https://github.com/DotaOps/DotaOps/issues/144), organizer + object capability in PLAYER + aktivni Captain | V36 in Spring avtorizacijo pokrivajo testi. Ni dokazano prek dveh živih računov. |
| **Že implementirano na novejšem kandidatu** | #146, #157, #159, requester scope, linkage in durable worker lease | Lokalni `219ed4b` pred temi spremembami. Novejši diff vsebuje scoped analytics/import in V37. Hosted `lease_expires_at`/claim podatkovni model prisoten, 905 povezanih ready uvozov. Ni živega requester, cross-organizer ali restart dokaza. |
| **Že implementirano na novejšem kandidatu** | #162–165, #167, #169–170 za stale response, snapshot, recent form, benchmarks, Compare V2, Team Analytics in normalizacijo | Novejši commiti in regresije kažejo implementacijo. Javni team view in normalizirani podatki potrjeni. Osebni snapshot, percentili, stale-response negativni test in Compare v zasebnem UI za ta pregled ostajajo odprti. |
| **Odprto, večina javnega minimuma obstaja** | #171, #173 in #177 za tournament/game detail, povezave in varna javna polja | Osem turnirjev, javna igra in detajli player/team/hero potrjeni. Statistični scope in zaščita na vseh povezavah zahtevata ločene pogodbene teste. |
| **Odprto in delno implementirano** | #158, #160, #161, #166 in #172 za bootstrap, kakovost, filtre, Hero Analytics V2 in Organizer Analytics | 127 herojev v referencah, brez null hero povezav v replayu. Filter na javni strani ohrani URL. Prazna baza, vse filter kombinacije, advanced hero in organizer sprejem niso dokazani. |
| **Neobvezno / prihodnost** | #30, #34, #168, #174, #176, #179, #184, #186, #187 | Celotni CD/DR, validacija modela, query budget, insight feed, mail/Discord, admin konzola, operativna opazljivost in produkcijski release so širši cilji. Draft model ali zunanji providerji ne pogojujejo zagovora. |

### Sledljivost zaključenih iteracijskih nalog

| Zahteve in issues | Acceptance stanje po kodi, testih in UI/API |
| --- | --- |
| #1–7, #29, #35–39, #60–61 | Repozitorij, frontend, backend, shema, JWT, CI in testni sloji so prisotni. Lokalni builda in CI za main sta dobra dokaza. Potreben je ločen dokaz zagona točne V43 revizije. |
| #8–10, #23–24, #40–43, #62, #70–72 | Profil, team, roster, realni API, Storage in Steam so v kodi, endpointih in testih. Na dan revizije jih ni mogoče šteti kot prehojene iz Vercela. Dokumentacija zgodnje iteracije ima zamike pri uploadu in bootstrapu. |
| #11–16, #44–50, #56 | Ustvarjanje in objava, prijave, staff, skupine, bracket, rezultati, advancement in javna API površina imajo ustrezno implementacijsko podlago. Za #13/#46 UI in omejitve sodniških mutacij še preveri glede na kasnejšo defer odločitev v V14. Za #14/#47 in #15/#48 je live replay dokaz ožji od acceptance kriterijev generatorja. |
| #17 | Zaprt issue zahteva sprotne posodobitve za prijave in rezultate. Pregled je potrdil posamičen refresh podatkov na javnem UI, avtomatske cross-session posodobitve pa ostajajo brez praktičnega dokaza. |
| #18–22, #33, #51–55 | Klient, lifecycle, normalizacija in refresh so prisotni. Provider smoke, 905 povezanih importov in neodvisne javne metrike dokazujejo jedro. Organizer import panel, private primerjava in retry še brez žive vaje. |
| #25–27, #31, #57–59 | #25 in #31 sta duplicate za #57/#59. Admin audit, in-app servis in demo seed so v repoju in testih. Zunanja dobava je ločen #176, odsotnost dokumentiranih demo računov pa ostaja P0-1. |
| #63 | Staging/backend je bil načrtovan in Render javno deluje. Ločen staging, restore in dokaz SHA niso potrjeni, zato širša #30 ostaja relevantna. |

Ključne odvisnosti za zaključek so **#185 → demo identiteta in testni podatki → #28/#149 preverjanje → zagovor**. Za release se vzporedno izvajata **#145 → granti + Storage regresija** in **#148 → build/test na istem SHA**. Issues niso bili spremenjeni.

## G. Minimalni zaključni načrt

| Čas na voljo | Vrstni red, odvisnosti in čas | Merilo zaključka |
| --- | --- | --- |
| **1 delovni dan** | 1. Izberi in dokumentiraj točen kandidatski SHA in tri deployment vezi (0,5–1 h). 2. V odobrenem izoliranem demu usposobi PLAYER kapetana in ORGANIZER (2–3 h). 3. Pripravi dve ekipi in en manjši turnir (1–2 h). 4. Prehodi prijavo, odobritev, vnos rezultata, javni prikaz in oba login testa (2 h). Vzporedno ovrednoti high/critical in označi preostale release gate-e. | Če katera prijava ali operativni tok še pade, uporabi preverjeni javni scenarij kot rezervni prikaz in ga ne predstavi kot celotno funkcionalno validacijo. |
| **3 delovni dnevi** | 1. Prvi dan izvedi zgornji scenarij. 2. Na istem kandidatu patchaj kompatibilne odvisnosti, preglej advisory reachability in pripravi ozek popravek ACL/policy (1–1,5 dneva, zahteva odobreno okolje in migracijo). 3. Ponovi Cypress, PostgreSQL regresije na izoliranem odobrenem cilju oziroma aktualnem CI, smoke po deployu ter vajo dveh vlog (0,5–1 dan). | Prijavi in cikel uspešni, kritične zaznave obravnavane, demonstrirani deploy in migracija sledljiva. Po potrebi omeji Steam na email demo, dokler #147 ni potrjen. |
| **1 teden** | 1. Izvedi tridnevni načrt. 2. Dodaj izolirane vaje za skupine, bracket, popravek rezultata, restart in obvestilo (0,75–1 dan). 3. Preveri dve paralelni approval zahtevi, #147 in en signed upload. Odpravi samo potrjene regresije, ki vplivajo na demo (0,5–1 dan). 4. Posodobi README, fallback sliko/not-found in ponovi suho vajo (0,5 dneva). | Obnovljiv demonstracijski scenarij, zapis različic/testov in stabilen obseg. Širše nove funkcije odloži. |

**Operativni sprejem po P0-1**
Organizer ustvari in objavi kratek turnir z najmanjšim podprtim rosterjem. Kapetan odda prijavo. Organizer jo odobri, pripravi bracket ali skupine, razporedi tekmo, vpiše veljaven rezultat in pokaže posledično stanje na javni strani. Drugi preverjeni organizer nima dostopa do tuje operacije v obrambnem testu. V snapshotu primerjaj zapis rezultata, lestvico in ciljni match slot. Dodatno preveri duplikat prijave, premalo ekip, poskus neveljavnega rezultata, check-in okno in popravek že vpisanega rezultata. Za demo s skupinami uporabi dejanske group vrstice. Za izbiro formata ločeno preveri `single_elimination`, `groups_playoff` in `round_robin`. Upoštevaj, da lokalni `TournamentBracketService` generira single-elimination drevo. [Formati](../backend/src/main/java/si/um/feri/dotaops/backend/tournament/domain/TournamentFormat.java#L8) · [Generator](../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/TournamentBracketService.java#L42)

## H. Demo računi in podatki

| Račun ali identiteta | Predvidena uporaba | Prijava v tej reviziji |
| --- | --- | --- |
| `demo.organizer@dotaops.local` | Dokumentirani ORGANIZER, objava in upravljanje testnega turnirja | **Testirana, neuspešna**. Vercel Auth 400, cilj nima tega računa. |
| `demo.player1@dotaops.local` | Dokumentirani PLAYER, ekipa, kapetan in prijava | **Testirana, neuspešna**. Vercel Auth 400, cilj nima tega računa. |
| `demo.player2@dotaops.local` do `demo.player30@dotaops.local` | Dodatni playerji starega SQL seeda | **Posamična prijava ni bila testirana**. Nobeden v tem razponu ne obstaja v Authu pregledanega projekta. |
| Obstoječi ADMIN v pregledanem Supabase | Administrativne operacije, identificiran samo po številu profilov | **Ni testirana**. ADMIN ni primeren nadomestek za dokaz objektnih pravic ORGANIZER-ja. |
| Obiskovalec brez prijave | Javni turnirji, hero/team/player statistika, igre in filter | **Testirano in uspešno**. To je trenutno najbolj zanesljiva demonstracijska identiteta. |

Dokumentirani stari seed ima `scripts/seed-demo.ps1`, SQL za seed/reset/verify in navodila za Auth. Novejši oddaljeni repo ima drug hosted replay in opis determinističnih fingerprintov. Pregledani rezultati dokazujejo pripravljen referenčni snapshot novejšega replaya. Zagon seeda, ponovni zagon in primerjava dveh svežih seedov v tej reviziji niso bili izvedeni. Odsotnost duplikatov v enem prebranem snapshotu je enkratni rezultat. [Seed navodila](backend-demo-seed.md) · [Hosted demo](https://github.com/DotaOps/DotaOps/blob/f11611f/docs/hosted-demo.md)

**Zagovarjati je mogoče** 8 javnih dogodkov, končane serije, 905 normaliziranih iger, junake in scope filtriranje. **Potrebna je dodatna priprava** za aktiven check-in, skupinske lestvice, pisanje rezultatov, Demo Hero Mastery/Compare s prijavljeno lastno zgodovino, upload in obvestila. Javne poglede je mogoče prikazati brez ročnega popravljanja baze.

## I. Scenarij zagovora, 12 minut

### Preverjeni javni scenarij

| Čas | Kaj pokažeš | Izjava, ki jo lahko podpreš |
| --- | --- | --- |
| 0:00–1:15 | Domača stran in zemljevid arhitekture | DotaOps povezuje Dota 2 turnirsko organizacijo in analitiko. Next.js prikazuje podatke, Spring uveljavlja pravila, Supabase hrani Auth in poslovne podatke. |
| 1:15–3:00 | `/turnirji`, odpri The International 2026, zavihek Bracket in zadnjo igro serije | Javni obiskovalec lahko pride od turnirja do serije in posamezne igre. Osem turnirjev, 427 serij in 905 iger je preverjenih v bazi. |
| 3:00–4:45 | `/stats/matches/8960991322` | Pokaži draft, rezultat, timeline in laning. Razloži razliko med serijo in igro. Modelskih odstotkov ne predstavljaj kot uraden OpenDota podatek. |
| 4:45–7:00 | `/stats`, izberi The International 2026, osveži. Odpri Hoodwink, Team Spirit in igralca prek povezave. | Filter ima stabilen URL. Pri Hoodwink loči skupni ogled 404/184, 45,54 % in vrednost za en turnir. |
| 7:00–8:35 | Diagram `OpenDota → import → match_games + match_players → API → UI` | Pokaži `dota_match_id` kot identiteto igre in slot igralca kot del idempotentnega ključa. Svež import razloži na že pripravljenem rezultatu. |
| 8:35–10:20 | Povzetek PostgreSQL/V43, relacije in en SQL primer | Število zmag in deljenje sta preračunana neodvisno. RLS in granti sta ločena sloja. |
| 10:20–12:00 | Guest gate prek `/organizator` in `/analitika`, nato zaključek | Obiskovalec se preusmeri na login in zaščiten profilni API vrne 401. Objektne vloge in canonical writer razloži s shemo ter pokaži omejitve pregleda. |

**Zamenjava dela scenarija po uspešni vaji**
Odseku 8:35–12:00 dodaj oziroma zamenjaj do tri minute z dejansko prijavo ORGANIZER-ja in PLAYER kapetana, odprto prijavo ter javnim rezultatom že pripravljene testne tekme. Ta segment je trenutno pogojen s P0-1. Novejši repozitorij ima svoj [12-minutni demo script](https://github.com/DotaOps/DotaOps/blob/f11611f/docs/demo-script.md), ki predpostavi že vzpostavljene prijave.

### Možna vprašanja komisije

| Vprašanje | Kratek odgovor |
| --- | --- |
| Zakaj Next.js, Spring in Supabase? | Next loči javne in zasebne UI poglede. Spring centralizira domeno, avtorstvo in transakcije. PostgreSQL uveljavi relacije, edinstvenost in politike. Supabase zagotavlja Auth in Storage. |
| Ali je kapetan posebna sistemska vloga? | V modelu je kapetan lastnost aktivnega članstva PLAYER-ja v konkretni ekipi. Organizer je globalna vloga z objektno omejenim dostopom. ADMIN je eksplicitna sistemska izjema. |
| Kako preprečite dve kopiji OpenDota tekme? | Stabilen `dota_match_id` in enolični player slot na igro. Uvoz ima lifecycle in dogodke. Novejši worker uporablja claim/lease podatke. |
| Zakaj normalizacija in ne samo surovi JSON? | Stabilne relacije, tipi in indeksi omogočajo ponovljive poizvedbe in izračun metrike v točno določenem grainu. Raw podatki so namenjeni internemu toku. |
| Kako se izračunata KDA in win rate? | Za prikazani javni SQL vzorec je win rate `wins / count` in KDA `(sum kills + sum assists) / max(1, sum deaths)`. Uporabimo enak nabor eligible vrstic kot API. |
| Kako ločite javne in zasebne igre? | Aplikacijsko povezavo igre do turnirja, dovoljen lifecycle in public zastavico preverja backend. V40 in V41 dodatno omejita DB read poti. Najmanjši potrebni granti še zahtevajo delo iz #145. |
| Kaj če OpenDota odpove? | Klient ima timeout, omejene poskuse in klasificirane napake. Testi simulirajo timeout, 429 in 5xx. Na demo okolju lahko prikažemo že uvožene pripravljene podatke. |
| Kaj dokazuje Flyway? | Oddaljena zgodovina vsebuje 43 uspešnih migracij. CI za preverjeni oddaljeni SHA izvede tudi čist PostgreSQL smoke. Lokalni checkout ima V36, zato ga ne predstavljamo kot isto release revizijo. |
| Zakaj je javni replay dovolj velik, vendar manjka prijava? | Replay zagotavlja bogato zgodovino 2026. Aplikacijski Auth in namenski živi workflow sta ločena predpogoja. V pregledanem Auth projektu ni dokumentiranih računov za star seed. |
| Kaj je bilo dejansko preverjeno glede varnosti? | Katalog grantov, RLS in navaden guest gate, izbrani regresijski testi in odvisnosti. Scope dveh organizer računov in Steam logout na cilju zahtevata ločeno vajo. |

## J. Funkcionalnosti za prihodnost

- Zunanji email/Discord, samostojne razširjene sodniške vloge, celoten admin operativni UI in confidence-aware insight feed.
- Napredni podatkovni razrezi Hero Analytics V2, širša avtomatizacija benchmarkov in trening/validacija Draft Simulation. Trenutni javni prikaz osnovnih analitičnih metrik zadostuje za razlago.
- Obsežen API refaktor, frontend component suite za vse komponente, centralizirana opazljivost, večinstančni load test, avtomatski restore in celoten produkcijski release proces.
- Pri produkcijski uporabi imajo ustrezni ACL-ji, dosegljive varnostne zaznave in session lifecycle še naprej svojo prioriteto iz E.

## K. Omejitve, sledljivost in stanje sprememb

- Pregled je uporabil tri ločene plasti dokazov. **Lokalno** `219ed4b` za build, izvorno kodo in teste. **Objavljeno** Vercel/Render za brskalnik, javni HTTP in običajno demo prijavo. **Bralno** Supabase katalog/SQL ter GitHub javne metapodatke in CI. Objavljena UI, SQL in API števila se ujemajo, Auth zahtevi sta šli do pregledanega projekta. Točnega SHA obeh deployev nisem mogel potrditi.
- Po usmeritvi uporabnika za pregled ni bila uporabljena lokalna PostgreSQL baza. Pred to usmeritvijo sta se začela Docker Desktop in priprava začasnega PostgreSQL procesa. Začasni PostgreSQL je bil ustavljen. Mapa izven repozitorija ostaja neaktivna, ker je izvajalnik samodejno zavrnil zahtevo za rekurzivni izbris. Lokalni backend testni profil uporablja svoj vgrajeni pomnilniški H2 le med obstoječimi testi. Docker baze nisem zagnal.
- Na Supabase podatkih so bile izvedene bralne poizvedbe. Oddaljene migracije, seedi, čiščenje, destruktivne operacije, aplikacijski zapisi in produkcijski deploy niso bili sproženi. Obe dokumentirani Auth prijavi sta bili zavrnjeni. To omeji presojo prijavljenih tokov in validiranih write scenarijev. Aktualni CI je neodvisen dokaz PostgreSQL faze, lokalni integracijski testi ostajajo preskočeni.
- Brez dokazov o živem pozitivnem toku ostajajo registracija, potek/refresh/odjava veljavne seje, drugi organizer in admin, celoten turnirski zapis, skupine, retry outboxa, Storage upload, worker restart, ponovni seed in zasebne analitične funkcije. Varnostni pregled uporablja obrambne teste in konfiguracijske dokaze. Odsotnost izrabe, zanesljivost pod visoko obremenitvijo in celovit pregled skrivnosti v deployu niso dokazani.
- GitHub Issues in PR so bili brani. Project Board zahteva `read:project`. Vizualnost poročil DOCX ni bila predmet pregleda, uporabil sem besedilo projektnih poročil. Testi in buildi so ustvarili običajne Git-ignorirane artefakte, vključno s Cypress posnetkom neuspeha.
- Edina namerna sprememba v repozitoriju je to poročilo. Aplikacijska koda, migracije, testi, GitHub issues in veje se v okviru naloge niso spremenili. Commit in push nista bila izvedena.

## Končna odločitev

**NO-GO za celoten zagovor v trenutnem stanju.** Po uspehu P0-1, uskladitvi točnega kandidata in obravnavi P1 varnostnih ugotovitev je dosegljiv GO. Rezervni javni 12-minutni scenarij ima trenutno dovolj preverjenega materiala.

| Vprašanje | Odgovor |
| --- | --- |
| 1. Ali lahko prenehamo z dodajanjem funkcionalnosti? | **Da.** Čas porabite za pripravo demo identitet, različice, stabilnosti in omejenih varnostnih sprememb. |
| 2. Ali projekt izpolnjuje osnovne zahteve? | Jedro je večinoma implementirano. Javni turnirji in analitika so potrjeni, izpolnitev celotnega operativnega toka na cilju je še odprta. |
| 3. Ali vse glavne funkcionalnosti pravilno delujejo? | **Ne na ravni preverjenega deploya.** Javni tokovi delujejo, dve demo prijavi sta neuspešni. Zaščitenih glavnih funkcij ni bilo mogoče uspešno prehoditi. |
| 4. Ali se lahko med zagovorom sesuje? | Javne glavne strani in Render health so delovali. Neposredna tveganja za ponovitev so neuspešna prijava, daljši prvi odziv in zunanji slikovni viri. Restart in daljša zanesljivost nista bila preizkušena. |
| 5. Ali obstajajo resne varnostne težave? | **Da.** Preširok profilni dostop v Data API in DB ACL ter neobravnavani ranljivi razponi odvisnosti. Dopustnost specifičnih deploy poti je odvisna od konfiguracije. |
| 6. Kaj moramo nujno popraviti? | P0-1, nato isti kandidat za deploy in E2E, P1-1/P1-2, ter Steam lifecycle, če Steam ostane del obsega. Ponoviti je treba prehod od prijave do javnega rezultata. |
| 7. Kaj lahko pustimo nedokončano? | Email/Discord, napredne eksperimente analitike/modelov, polno admin konzolo, širši CD/DR in query-budget refaktor. |
| 8. Koliko dela še potrebujemo? | **2–3 delovne dni** ob dostopu do deploya in izoliranega Supabase demota. Prvi dan rešuje praktični prijavljeni demo, preostali čas pokriva varnost in regresije. |
| 9. Ali imamo dovolj demo podatkov? | **Da za javni del.** Za organizatorske in player vloge potrebuješ preverjene prijave, aktiven testni turnir in pri prikazu lestvice dejanske skupine. |
| 10. Ali bi ga v trenutnem stanju priporočil za zagovor? | Javni prikaz je pripravljen. Za zagovor, ki zahteva tudi celoten PLAYER/ORGANIZER proces, priporočam najprej izpolnitev zgornjih pogojev. |
