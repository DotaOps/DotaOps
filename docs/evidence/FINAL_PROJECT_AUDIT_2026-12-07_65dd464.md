# DotaOps – ponovljena celovita revizija pred zagovorom

**Datum** 7. december 2026
**Revidirani checkout** `development` @ `65dd464e03f529a8a236381752cee65da0811432`
**Oddaljeni main** `f11611f37e0094aef5d517ec81a6ecd4c31c1ef9`
**Prejšnja revizija** 6. december, lokalni 219ed4b (`FINAL_PROJECT_AUDIT.md`, v zgodovini gita pri `3241c59`)

## A. Povzetek za odločitev

**NO-GO za poln zagovor s prijavljenima vlogama. GO za preverjeni javni scenarij.** Po pullu je lokalni checkout usklajen z oddaljenim `development`. Med aktualnima `main` in `development` se razlikujeta samo `.gitignore` in prejšnje poročilo. Izvorna aplikacijska koda in migracije so torej enake. Približno 600 spremenjenih datotek glede na prvotni checkout pomeni, da je bil potreben nov pregled implementacije. [GitHub primerjava](https://github.com/DotaOps/DotaOps/compare/219ed4b...65dd464) · [PR #139](https://github.com/DotaOps/DotaOps/pull/139)

**Novejši checkout dejansko vsebuje** javni `/stats` in strani junakov, igralcev, ekip ter iger, napredne vsebine posamezne igre, trajni OpenDota worker, povezane in standalone uvoze, naprednejše osebne analitike, Compare V2, Team Analytics ter razširjeno testno zbirko. Koda je zgrajena. **731 backend testov** in **244 frontend unit testov** je uspelo. Aktualni GitHub CI je uspešno izvedel **136 PostgreSQL integracijskih testov**. **24 javnih in guest Cypress testov** je uspešnih. Vseh **43 Flyway checksumov** lokalnih datotek se ujema s Supabase.

**Glavni manjkajoči dokaz je operativni demo.** V pregledanem DotaOps-demo projektu je 163 PLAYER profilov, 1 ADMIN in 0 ORGANIZER profilov. Oba stara demo računa iz README sta namenjena lokalnemu seedu. Na objavljenem demu ju Auth utemeljeno zavrne, ker ne obstajata. Novejša hosted navodila zahtevajo ločeno pripravljen organizatorski račun in Steam playerja. Na trenutnem prijavnem zaslonu Steam vstop ni viden. Uspešna prijava namensko pripravljene vloge na cilju zato ostaja pogoj za potrditev ekipnih, turnirskih in zasebnih analitičnih tokov. [README demo logini](../tutorials/run-locally.md#7-open-the-app-and-sign-in) · [Hosted logins](../how-to/hosted-demo.md#5-logins-without-a-shared-password)

**Varnostni zaključek se ni zaprl s pullom.** Katalog potrdi odstranitev neposrednega navadnega poslovnega `INSERT/UPDATE/DELETE` za browser vloge in zaprtje dostopa do analitičnih pogledov. Javni SELECT profilov še vedno vključuje širši nabor polj, zasebne funkcije imajo široke DB ACL in oba dependency skena imata zaznave. Prioritete so obravnavane v E. [#143](https://github.com/DotaOps/DotaOps/issues/143) · [#145](https://github.com/DotaOps/DotaOps/issues/145) · [#148](https://github.com/DotaOps/DotaOps/issues/148)

**Priprava** En delovni dan za usposobitev demo računov, izbor enega kratkega turnirskega scenarija in vajo, če ima ekipa dostop do potrebnih nastavitev. **2–3 delovne dni** za ciljne popravke odvisnosti, privilegijev, navodil in ponovitev testov. Funkcionalni obseg zamrznite.

### Načrt in dejanski obseg

1. Preveri Git, lokalna navodila in novejše zahteve, arhitekturo, API, reporte iteracij, README in GitHub evidence.
2. Zgradi Spring in Next. Izvedi obstoječe teste, odvisnostne skene in preberi aktualni CI.
3. Na Vercelu in Renderju preveri javne ter zaščitene poti, uporabniške interakcije, robne primere, odzivnost, odzivne čase in dejanske prijavne možnosti.
4. Iz Supabase preberi shemo, Flyway, privilegije in podatke, ponovno izračunaj pomembne metrike. Vse SQL poizvedbe v `BEGIN READ ONLY`.
5. Uskladi izvedbo z zahtevami in izberi dokazljiv demo scenarij. Lokalni PostgreSQL ali Supabase stack ni predpogoj tega pregleda.

### Izvor zahtev in arhitektura

Iteracije uvajajo najprej Auth, profile in ekipe, nato življenjski cikel turnirja, skupine, tekme in rezultate, zatem OpenDota, analitiko, hranjenje slik in operativno preverjanje. Stare zahteve za zunanjo dostavo, širši sodniški UI in napovedne eksperimente obravnava novejši roadmap ločeno. Pregled uporablja [začetno iteracijo](../archive/reports/Iteracija_1_DotaOps_pregled.md), [backend vodič](../archive/backend-guide.md), [model vlog](../reference/security-and-role-model.md), [analytics scope](../reference/analytics-source-and-scope.md), [javni API](../reference/public-analytics-api.md), [release baseline](../archive/release-baseline.md), [hosted demo](../how-to/hosted-demo.md) in repozitorijske zapise prejšnjih iteracij.

Next App Router in React prikazujeta javne ter zaščitene poglede, Supabase SSR podpira sejo. Render izvaja Spring MVC/Security, validacijo, servisna pravila, JDBC poizvedbe in workerje. Spring je kanonični pisec poslovnih vrstic. PostgreSQL/Flyway uveljavlja povezave, omejitve, RLS in analitične poglede. Supabase zagotavlja Auth in Storage. OpenDota dobavlja statistiko tekem. Napredna normalizacija od V39–V42 hrani časovnice, cilje, teamfighte in draft. Spring iz relacijskih podatkov sestavi uporabniško, application-linked in javno analitiko. Obvestila uporabljajo in-app outbox.

## B. Ocene področij

Ocene merijo kombinacijo obsega implementacije, dejanskih preverjanj in pripravljenosti za zagovor. **9–10** pomeni prehojene glavne in robne scenarije na ciljni reviziji. **7–8** pomeni dobro potrjeno jedro z jasno omejitvijo. **5–6** pomeni manjkajoč bistven runtime dokaz ali potrjeno vrzel. Nižja ocena je utemeljena, če bistveni tok ne deluje oziroma manjka.

| Področje | Ocena | Podlaga |
| --- | ---: | --- |
| Frontend | 8/10 | Uspešen build, 244 unit testov, 24 javnih E2E, navigacija, filtri, 404 v Stats in mobilne širine. Zasebni E2E brez hosted identitete, nekaj javnih napak. |
| Backend | 8/10 | 731 uspešnih lokalnih testov ter zeleni aktualni PostgreSQL CI. Render health in javni redni API delujeta. Zaščiten zapis na cilju ni bil izveden. |
| Podatkovna baza | 8/10 | Vseh 43 migracij se ujema po imenu in checksumu. Dober vzorec FK in poslovne integritete, preostali ACL. |
| Avtentikacija | 5/10 | Guest guard in zavrnitev neveljavne prijave sta praktično potrjena. Named hosted login, refresh in logout še brez živega dokaza. |
| Varnost | 5/10 | V35/36/40/41 in regresije izboljšajo mejo. Preširoki profilni in funkcijski ACL ter odvisnostni advisoryji ostajajo. |
| Turnirski sistem | 7/10 | Zasebni servisi imajo pokritost CI, javni prikaz serij, rezultatov in playoff rund potrjen. Dejanski sveži celotni operativni tok še potrebuje demo. |
| Analitika | 9/10 | Nov javni vmesnik, vse štiri tabele, podrobnosti in grafi potrjeni. Neodvisni SQL potrdi reprezentativen vzorec. Zasebni Compare, Me in Mastery ostajajo brez žive seje. |
| OpenDota | 8/10 | Provider smoke, 905 ready importov, V37 durable worker in testi. Svež izvoz/import in restart na cilju brez živega preizkusa. |
| Demo podatki | 7/10 | 8 dogodkov in 905 iger z dobrim pokritjem. 0 odprtih turnirjev, skupin in namenskih legacy Auth računov. |
| Testi | 8/10 | Razširjeni Java/JS/Cypress testi in PostgreSQL CI. Frontend CI ne zažene unit/E2E, zasebni Cypress potrebuje pravi testni account. |
| Docker in deployment | 7/10 | Compose se razčleni, produkcijski Next build se zažene, Vercel/Render dosegljiva. Kontejnerski runtime in točen deploy SHA nista potrjena. |
| Dokumentacija | 7/10 | Novejši replay, API in model documentation so uporabni. Hosted scenarij anticipira organizer analitiko in Steam vstop, ki ju današnji pregled ne potrdi. |
| Pripravljenost na zagovor | 6/10 | Javni scenarij ima dovolj dokazov. Za polni zagovor ostaja ena kritična operativna odvisnost in nekaj ozkih varnostnih nalog. |

## C. Matrika zahtev in dejanske implementacije

**PASS** pomeni uspešen praktičen preizkus na navedeni ravni. **FAIL** pomeni opaženo napako. **PARTIAL** pomeni preverjen del ali manjkajoče merilo. **NOT TESTED** pomeni praktično nepreverjen tok. **NOT IMPLEMENTED** in **NOT APPLICABLE** opisujeta odsotnost ali neuporaben obseg. Koda, fixture test in živ tok so v stolpcu z dokazi zapisani ločeno.

| Osnovna zahteva ali dodatna možnost | Implementacija in dokaz | Status | Za demonstracijo |
| --- | --- | --- | --- |
| Javni katalog, iskanje in turnir (#10, #56) | Na Vercelu 8 dogodkov, veljavni neposredni URL-ji, prikazane serije in povezave. Prazen operativni nabor je viden v števcih. | PASS | Da, zgodovinski turnir in javni rezultat. |
| Javni neobstoječ URL in napaka | Neobstoječ game/hero/team/player vrne 404. Neobstoječ slug turnirja na Vercelu vrne 200 in error boundary. | PARTIAL | Na predstavitvi uporabi potrjene URL-je. |
| Registracija in obrazci (#3, #39) | Vizualni PLAYER/ORGANIZER izbor, prazen submit sproži HTML validacijo. Oddana veljavna registracija ni bila izvedena. | PARTIAL | Pripravljena računa za vajo. |
| Prijava, odjava, refresh in potek (#7, #39, #70–72, #147) | Guest 401 in preusmeritve, legacy demo Auth 400, validacija JWT in token testi. Veljavna hosted prijava, odjava in refresh niso potrjeni. | PARTIAL | P0 je obvezna vaja namenskih računov. |
| Zasebni profil, avatar in Steam (#8, #23, #24, #40, #41, #62, #70–72) | UI, API, Storage helperji in testi. Na hostanem loginu ni Steam gumba, tri Storage buckete prazne. | PARTIAL | Zasebni prikaz in write nepreverjena, izpusti Steam/Storage do vaje. |
| My Team, roster, vabila, kapetan (#9, #42, #43, #178) | Refreshed My Team UI, team endpointi, capability in testi. V bazi 38 ekip ter 0 podvojenih aktivnih članstev po profilu. | PARTIAL | Prehojen tok zahteva PLAYER/kapetana. |
| Organizer ustvari, objavi in začne (#11, #44) | `/organizator`, Spring servisi, DTO validacija in CI testi. Objavljen cilj nima potrjenega ORGANIZER profila in svežega živega cikla. | PARTIAL | Potreben namenski turnir. |
| Prijava ekipe, odločitev in check-in (#12, #45) | 121 zgodovinskih approved registracij. 0 check-in timestampov in 0 aktivnih dogodkov, kjer bi se vaja lahko začela s prijavo. | PARTIAL | Vajo pripravi ločeno. |
| Sodniške vloge, staff in avtorizacija (#13, #46, #144) | Objektno upravljanje in 8 staff zapisov. V14 je širše referee/analyst mutacije odložil. Živa cross-organizer kontrola manjka. | PARTIAL | Osnovna ORGANIZER zmožnost je potrebna. Razširjeni staff UI je poznejši obseg. |
| Groups/round-robin in standings (#14, #47) | Skupine, standings service in testi. Replay vsebuje 0 dejanskih skupin. | PARTIAL | Za lestvico potreben fixture s pravimi group vrsticami. |
| Single elimination, groups + playoff, bye in advancement (#15, #48, #50) | Generator in testni scenariji. Na Vercelu klik Bracket pokaže playoff. Vsi replay sloti so ročni, 0 povezav na rezultat prejšnje tekme. | PARTIAL | Da za branje. Operativno napredovanje s svežim rezultatom je pogojno. |
| Razpored, rezultat, popravek in zaključek (#16, #49) | Uporabniški in servisni tok ter testi. Serije se v SQL ujemajo s številom iger. Živ vnos in popravek na cilju nista izvedena. | PARTIAL | Pokaži obstoječe rezultate, zapis le po vaji. |
| Javni/private lifecycle (#145, #146) | V40/V41, API filtri, odsoten draft fixture. Preostali javni profilni dostop ločen. | PARTIAL | Javno potrjeno. Zasebnost dejanskega drafta na cilju še brez testne vrstice. |
| OpenDota client, worker, sync, linkage in normalizacija (#18–20, #51–55, #157, #159) | V37, uvozni lease, V39–V42, testi in javni provider smoke; 905 ready application-linked iger. | PARTIAL | Prikaži že uvoženo igro. Svež import, retry in restart po vaji. |
| Javna analitika, ranking, game/player/team/hero (#22, #56, #169–173, #177) | Vercel in Cypress pregled štirih tabel, URL filtrov/sorta in globokih povezav. SQL preveri heroje in en team primer. | PASS | Da. |
| Personal, Recent Form, benchmark, Hero Mastery, Compare V2 (#33, #161, #163–167, #169) | Implementacija, frontend fixture spec-i in backend testi v checkoutu. Prikaza s pravo sejo in filtriranih praznih osebnih profilov ni bilo. | PARTIAL | Pokaži javno zgodovino, zasebno po vaji. |
| Outbox, obvestila in audit (#26, #57, #58, #156, #175) | Backend endpointi in testi; outbox v cilju je prazen, admin UI za gosta zaprt. | PARTIAL | In-app retry in audit prikaz le po vaji. |
| E-pošta in Discord (#25, #176) | Zunanja providerja sta placeholderja, odprta ločena naloga. | NOT IMPLEMENTED | Dodatno. |
| Draft Simulation (#34) | Izbira/ponastavitev 5 + 5, prediction HTTP 200 in prikazanih 56,5 % / 43,5 %. Kakovost modela ni bila neodvisno ovrednotena. | PASS | Dodatni tehnični smoke. Game win chance je ločen model. |
| Celotni CD in restore (#30, #186, #187) | Delujoča deploymenta in CI. Celotni CD/restore dokaz ter deployment SHA za oba runtimea manjkata. | PARTIAL | Dovolj en zamrznjen demo kandidat in rezervni javni scenarij. |



## D. Rezultati tehničnih preverjanj

### Backend, PostgreSQL CI in migracije

| Preverjanje | Izid |
| --- | --- |
| `backend/mvnw.cmd -B clean verify -Dspring.profiles.active=test` | `BUILD SUCCESS`. **861 evidentiranih, 731 opravljenih, 0 neuspešnih, 0 napak, 130 preskočenih**. Zgrajen Spring Boot JAR. Java 21, Windows, lokalni SHA `65dd464`. |
| Backend GitHub Actions, isti SHA | Step test znova 861 z 130 preskoki. Package uspešen. Ločen **PostgreSQL integration: 136 opravljenih, 0 neuspešnih, 0 napak, 0 preskočenih**. CI je na čistem PostgreSQL 16 z Auth shimom izvedel in validiral vseh 43 Flyway migracij. [Logs](https://github.com/DotaOps/DotaOps/actions/runs/47775351555/job/146481192836) |
| Dejansko Supabase stanje | PostgreSQL 17.12, Flyway V1–V43, 0 neuspešnih. Neodvisno primerjani filename, verzija ter podpisani CRC32 normaliziranih UTF-8 vrstic. **43/43 checksumov se ujema, 0 manjkajočih ali dodatnih verzij.** |

Lokalna preskočena integracijska faza in CI sta dva ločena izida. Lokalni obstoječi profil uporablja H2 v procesu in ima Flyway ter delavca izklopljena. Revizija ni zagnala lokalnega PostgreSQL, Supabase ali Docker DB servisa. Lokalni in CI testni zbirki pokrivata controller validacije, JWT in vloge, ekipe, turnirje, skupine, bracket, match lifecycle, advancement, outbox, import scope, claim/lease, Storage, analitiko ter migracije. [Backend CI](../../.github/workflows/backend-ci.yml) · [Testni profil](../../backend/src/test/resources/application-test.properties)

### Frontend in ponovljivi modelni testi

| Preverjanje | Izid |
| --- | --- |
| `npm ci` | Uspešno, Node 24.15, npm 11.14. |
| `npm run test` | **244 PASS**, 72 suites, 0 fail/skipped. |
| `npm run lint` | 0 errors, 5 opozoril o neuporabljenih simbolih iz `tournament-data.ts`. |
| `npm run typecheck`, `npm run build` | Oboje uspešno. Next.js 16.2.6. Build vsebuje `/stats` in vse štiri dinamične Stats podstrani. |
| `npm run start -- --hostname 127.0.0.1 --port 33231` | Startup v 574 ms, `GET /login` vrne 200 in pravi naslov. Začasni frontend ustavljen po preizkusu. |
| GitHub frontend CI | Pass za isti checkout. Pokriva namestitev, lint, typecheck in build z Node 20. `npm test` in Cypress v workflowu manjkata. Lokalni Node 20 preizkus za isti flag vrne `bad option: --experimental-strip-types`. [GitHub frontend-ci](https://github.com/DotaOps/DotaOps/actions/runs/47775351509) |
| Cypress Electron proti Vercelu in Renderju | **24 PASS, 0 FAIL, 0 preskočenih v petih javnih specifikacijah**. Public 1, protected 3, Stats 6, game 5, details 9. Ostalih osem specifikacij z zahtevano veljavno sejo oziroma auth fixtureom ni bilo zagnanih proti deljenemu cilju. |
| `python -B -I -m unittest discover -s tools/replay` | **145 evidentiranih, 144 PASS, 1 preskočen DB test, 0 napak** po namestitvi NumPyja v začasni Python venv izven repozitorija. Prvi poskus brez NumPyja ni naložil modelnega modula. |
| Sonar | SonarQube job je zelen, njegova faza skeniranja pa preskočena. Za `main` prejšnji ločeni SonarCloud check kaže uspeh. Oboje je treba razumeti kot različna izvajanja. [Aktualni SonarQube job](https://github.com/DotaOps/DotaOps/actions/runs/47775351527) · [SonarCloud main](https://github.com/DotaOps/DotaOps/runs/146134110073) |

Cypress je uporabil `public.cy.ts`, `protected-routes.cy.ts`, `public-stats.cy.ts`, `public-stats-game.cy.ts`, `public-stats-details.cy.ts` z Electron, `baseUrl` na Vercelu in `API_URL` na Renderju. Testi potrjujejo filtre, URL po reloadu, pravilno povezavo iz tabele na detajl, 404, tabelo win chance in širine pri izbranih viewportih. Osem neizvedenih zaščitenih specifikacij pokriva auth, organizer smoke, organizer linked games, player own imports, personal analytics, benchmarks, compare in team analytics. Potrebujejo veljavno sejo in deloma uporabljajo mocke poslovnega API-ja. Zavrnitev obeh starih testnih računov je bila izvedena s Playwrightom samo enkrat za vsak račun.

### Brskalnik in objavljeni frontend

- **Javne poti** `/`, `/turnirji`, `/turnirji/[slug]`, `/stats`, `/stats/matches/[dotaMatchId]`, `/stats/heroes/[slug]`, `/stats/players/[profileId]`, `/stats/teams/[slug]`, `/draft-simulation`, `/login` in `/register`. Vse pregledane normalne javne poti prikažejo vsebino in ne samo 200.
- **Zaščitene poti** `/ekipe`, `/dashboard`, `/profile`, `/organizator`, `/analitika`, `/admin/audit` in `/portal-entry`. Neposredni obisk kot gost preusmeri na login ali prikaže omejitev prijave, glede na čas nalaganja. To pokriva guest guard.
- **Turnir** Playwright klik Bracket na BLAST SLAM IX in The International 2026 pokaže playoff runde, ekipe in rezultate. Povezave G1–G3 vodijo v match detail. Neobstoječ turnir `/turnirji/no-such-audit-tournament` na Vercelu vrne HTTP 200, JS Error in generično napako. Neobstoječa Stats igra in neznani detajli iz javnih Cypress primerov vrnejo 404.
- **Stats** spremenjeni tab, sort in turnirski filter ohranijo URL. Po ponovnem nalaganju je The International 2026 še izbran in prikazanih je 50 naloženih vrstic. Odprti so dve konkretni javni igri, Team Spirit, javni Larl in Hoodwink. V igri so prikazani draft, scoreboard, timeline, win chance, laning in razčlenitve. Objavljena UI stran Team Liquid za TI kaže 21 iger, 11 zmag, 52,38 % in 8 serij, 5 zmag.
- **Draft Simulation** preverjen izbor 5 + 5 junakov, zaključni prag avtomatsko sproži stateless prediction. HTTP 200 in vidnih **56,5 % / 43,5 %** za izbran primer. `Clear` vrne v prazno stanje. To je dokaz transporta in prikaza. Validacija modela za prihodnje napovedi je ločena od tega smoke testa.
- **Login in registracija** prikazani inputi, prijavni form in dve vloge. Prazen submit ustavi HTML validacija petih obveznih polj. Oddaja ne pošlje POST. Obe dokumentirani lokalni demo prijavi prejmeta Supabase Auth HTTP 400 na istem projektu, ki je predmet SQL revizije. V vidni objavljeni formi ni Steam prijavne akcije.
- **Odzivnost in konzola** pri 390 × 844 javni katalog, homepage, login, draft, Stats, detajl igre in turnirja nimajo horizontalnega raztezanja dokumenta. Cypress dodatno preveri širine za več Stats pogledov. Javni Stats vzorci nimajo opažene JS izjeme. Pri katalogu in homepageu zabeleženi neuspešni zunanji requesti za slike `static.gosugamers.net`, `ERR_BLOCKED_BY_RESPONSE.NotSameOrigin`. Neobstoječ turnir ponovi JS napako. Loading/error/empty kombinacije zaščitenih obrazcev ostajajo brez žive seje.

### Render API, OpenDota in zmogljivost

| Zahteva | Opaženo |
| --- | --- |
| `GET /api/health`, `GET /actuator/health` | 200 in `ok`; 200 in `UP`, tudi liveness/readiness skupini. |
| `GET /api/public/tournaments`, `GET /api/public/games?limit=1` | 200, paged `items`; 200, normalni podatki. |
| `GET /api/public/analytics/{heroes,teams,players,tournaments}?limit=3` | 200 za vse štiri kolekcije, po tri vrstice. |
| `GET /api/public/stats/heroes?limit=3` | 200, `items`, `page`, `scope`, `sort`, `direction`. |
| `GET /api/me/profile` kot gost | 401. |
| Neveljaven tip `limit=abc` na javnem hero API | 400 brez stack tracea. |
| CORS s `Origin` Vercela | `Access-Control-Allow-Origin` se z objavljenim frontendom ujema. |
| OpenDota `/matches/7894561230`, `/heroes` | HTTP 200, 10 igralcev in trajanje; katalog 127 junakov. |

Posamezne Render zahteve so trajale **350–973 ms**. Pri Playwrightu je javni katalog dosegel DOM v 475 ms, domov v 3.352 ms, Stats v 2.993 ms, TI game detail v 803 ms. Gre za enkratne meritve z iste delovne postaje, brez nadzora cachea in prometa. Javni E2E je pretekel v približno 36 sekundah. Dva bralna EXPLAIN ANALYZE iste kontrolne hero agregacije vrneta 126 grup. Čas izvajanja je 1.534,3 ms in ob ponovitvi 66,9 ms. Oba načrta imata 23.916 shared buffer hitov in 0 fizičnih shared readov. Razlika ne določa vzroka ali običajne latence. Restart, rate-limit stres in visok promet niso bili sproženi. Kritični SQL poizvedbeni proračun in morebiten N+1 ostajata #168, brez dokaza o blockerju na trenutnem naboru. [Vercel](https://dotaops-frontend.vercel.app/) · [Render](https://dotaops.onrender.com/api/health) · [OpenDota match](https://api.opendota.com/api/matches/7894561230)

`docker compose config --quiet` uspe. Compose opisuje frontend in backend z zunanjo povezavo. Next ima ločen build-time public API in server API base. Dockerfile sta večstopenjska. Docker slik v tej reviziji nisem gradil. Lokalni runtime preizkus je bil samostojni Next start, objavljeni backend pa je bil preverjen neposredno. Ponovljivost zagona aplikacije na drugem računalniku, prehod po restartu in dejanska deploy SHA obeh storitev ostajajo nepreverjeni. [Compose](../../docker-compose.yml) · [Frontend Dockerfile](../../frontend/Dockerfile) · [Backend Dockerfile](../../backend/Dockerfile)

### Podatki, kakovost, Auth in Storage

| Sklop | Bralni dokaz |
| --- | --- |
| PostgreSQL javna shema | 32 tabel, 32 PK, 68 FK, 29 UNIQUE, 111 CHECK, 174 indeksov, 82 politik. 0 navadnih javnih tabel z izklopljenim RLS in 0 nevalidiranih FK. |
| Identiteta in ekipe | 163 Auth uporabnikov s poslovnim profilom, 1 dodaten profil brez Auth. 163 PLAYER, 1 ADMIN in 0 ORGANIZER profilov. 38 ekip in 0 profilov z več aktivnimi ekipami. |
| Operativni turnir | 8 javnih končanih `groups_playoff` turnirjev, 427 končanih serij, 121 approved registracij, 8 staff postavk, 0 check-in timestampov in 0 skupin. 300 group-labeled tekem nima `group_id`. 854 ročnih slotov, 0 `source_match_id` povezav. |
| Uvoz in popolnost | 905 ready povezanih iger, 9.050 udeležencev, 2.715 import events, 127 herojev. Vseh 905 iger ima deset vrstic in znan zmagovalni team. 0 manjkajočih player profilov, herojev, izidov ali GPM/XPM v teh vrsticah. |
| Deduplikacija | 0 ponovljenih `dota_match_id`, 0 ponovljenih parov igra/slot, 0 nepripetih player FK, 0 serij s številom iger drugačnim od seštevka rezultata. |
| Robni primeri obstoječih podatkov | 1 profil in 1 hero brez iger. To je podatkovni obstoj robnega primera, brez živega zasebnega UI scenarija. Backend/JS fixture testi pokrivajo empty in manjkajoča polja. |
| Obvestila in Storage | Outbox 0 vrstic, `avatars`, `team-assets` in `dotaops-images` javni in brez objektov. Upload/confirm in dostava sta na cilju praktično nepreverjena. |

Glavne relacije so `auth.users → profiles → team_members/teams`, `tournaments → groups/registrations/matches → match_slots/match_games → match_players` ter `heroes` in `match_imports/events`. Napredne tabele katalogizira V39–V42, relevantni poslovni constraints pa se izvajajo v PostgreSQL CI. Demo snapshot je dovolj konsistenten za javne poglede. Ponovljivost novega seeda oziroma restore iz te revizije ne sledi. [Model in scope](../reference/analytics-source-and-scope.md) · [Hosted demo](../how-to/hosted-demo.md)

### Pravilnost reprezentativnih metrik

Neodvisna poizvedba poveže `match_players → match_games → matches → tournaments` in `heroes`. Upošteva javne končane turnirje, `ready` iger in znane izide. Računa vodilne metrike z `count(*)`, `count(*) FILTER (WHERE is_winner)`, `wins / games`, `(sum(kills)+sum(assists))/greatest(1,sum(deaths))`, `avg(gold_per_min)` in `avg(xp_per_min)`. Primerjava uporablja isti turnirski scope kot Render.

| Junak, turnir | Igre | Zmage | Win rate | KDA | GPM | XPM | SQL = API |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Hoodwink, DreamLeague Season 29 | 89 | 46 | 51,69 % | 2,94 | 350,52 | 529,48 | Da |
| Rubick, DreamLeague Season 29 | 79 | 31 | 39,24 % | 2,69 | 355,92 | 511,41 | Da |
| Mirana, The International 2026 | 73 | 34 | 46,58 % | 3,33 | 371,30 | 533,53 | Da |

Drug neodvisni SQL prešteje 21 iger Team Liquid na TI, 11 zmag, 8 serij in 5 zmag serije. Vse se ujema s scopeanim javnim team UI. Javna globalna Hoodwink stran kaže 404 iger in 45,54 % win rate. Glavni zaključek je doslednost izbranih scopeov. Za vse napredne metrike repo ponuja dokumentirane recompute skripte in Python fixture teste. Produkcijskega full-season recompute ali ponovnega treninga z zunanjimi podatki nisem sprožil. [Hero API](https://dotaops.onrender.com/api/public/analytics/heroes?limit=3) · [Team Liquid, TI](https://dotaops-frontend.vercel.app/stats/teams/team-liquid?tournamentId=9af5e94a-3b25-38c5-98fd-28da9d55db70) · [Validation results](analytics-validation-results.md)

### Varnost in meje dokazov

- **#143** Efektivni `INSERT/UPDATE/DELETE` na ravni tabel in column-level `INSERT/UPDATE` za anon/authenticated je v 32 javnih relacijah 0. Pregled V35 in testov potrjuje, da poslovne mutacije prek browser fallbackov zapira backend canonical writer. Profilno branje in zgolj `TRUNCATE` granti so ločene ugotovitve.
- **#144 / #146** V36 in Spring imata organizer+objektno zmožnost ter scope kapetana. Trenutna koda vsebuje izboljšan requester/manager scope uvoza in testne primere. Praktični dokazi so CI in bralni katalog, omejena hosted seja še manjka. Na cilju ni bil izveden cross-account oziroma obhodni poskus.
- **#145** V40/V41 sta uporabljeni. Na analitične poglede anon nima SELECT dostopa. Profilni policy je `USING true`, anon ima SELECT na celotni tabeli in na gaming-ID stolpcih. `authenticated` ima USAGE na `private` ter EXECUTE na 18 SECURITY DEFINER funkcijah, tudi analitičnem refreshu. Izpostavljenosti te sheme v Data API ni dokazano. [Supabase RLS in granti](https://supabase.com/docs/guides/database/postgres/row-level-security)
- **#148** `npm audit --omit=dev` vrne **7 produkcijskih paketov z zaznavami, 1 critical, 5 high in 1 moderate**. Celoten npm graf 23. Maven runtime in OSV `querybatch` vrneta **107 preverjenih koordinat, 16 paketov z advisoryji**. Med njimi Next 16.2.6, Tomcat 11.0.21, Spring MVC 7.0.7, Jackson in PostgreSQL JDBC. Reachability vsake zaznave in dejanski deploy build sta ločeni vprašanji. [Next.js](https://github.com/advisories/GHSA-6gpp-xcg3-4w24) · [Tomcat](https://github.com/advisories/GHSA-5m62-pw8w-7w9f) · [Spring MVC](https://github.com/advisories/GHSA-3chg-m5w7-qfv5) · [OSV](https://osv.dev/)
- **Skrivnosti in konfiguracija** `.env` in `frontend/.env.local` sta ignorirani in izven sledenih Git poti. Omejeni pregled lokalne Git zgodovine za pogoste oblike zasebnih ključev, GitHub/Supabase/OpenAI/AWS skrivnosti ni vrnil ujemanja. Vrednosti niso bile izpisane. Pregled ne vključuje zasebnih deployment nastavitev ali vseh vzorcev generičnih skrivnosti.
- **Rob API** normalni 401 in 400 brez stack tracea, stabilen CORS za Vercel. Pregledani binding ključnih SQL poizvedb, React izpis, auth filtre in obstoječi obrambni testi. Aktivni SQLi/XSS/obhod, produkcijski cookie replay in spremembe pravic niso bili izvedeni.

### OpenDota lifecycle in turnirsko zaporedje

V37 ima claim/lease worker in linked games API. V39–V42 dodajo tipizirane analitične podatke. Testi pokrivajo retry, 429/5xx in timeout, neveljaven JSON, idempotentnost, normalizacijo, hišne pozicije in public filtre. Podatki dokazujejo izhod celotne zgodovinske poti. Ponovljena zahteva za živ uvoz, crash recovery ter naknadni refresh produkcijskega workerja niso bili sproženi. [V37](../../backend/src/main/resources/db/migration/V37__linked_imports_and_import_worker.sql)

Za turnir so živo potrjeni odkritje, branje javnega stanja, serije, zgodovinski rezultati in Bracket. Prijavljen organizer create/publish, PLAYER prijava, odobritev, check-in, gradnja skupin ali bracketov, scheduling, vnos, sprememba rezultata in zaključek v cilju so dokumentirani kot neprehojena veriga. Zeleni PostgreSQL testi istih servisov podpirajo izvedbo in omogočajo usmerjeno vajo. Formati v modelu so `single_elimination`, `groups_playoff`, `round_robin` in `best_of_three_playoff`. Generator izdela single-elimination drevo. `groups_playoff` je v javnem replayu, `round_robin` in `best_of_three_playoff` nimata hosted vzorca. Servis napredovanja zna razrešiti tudi LOSER slot, če že obstaja. Avtomatski lower bracket ni potrjen. [Model formatov](../../backend/src/main/java/si/um/feri/dotaops/backend/tournament/domain/TournamentFormat.java#L8) · [Generator](../../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/TournamentBracketService.java#L42) Paralelne zahteve in sprememba rezultata z živimi ekipami ostajajo cilj izoliranega sprejemnega testa.


## E. Ugotovitve po prioriteti

»Potrjeno« pomeni praktično opažanje, efektivni katalog ali neposreden rezultat orodja. Statično tveganje potrebuje dodaten sprejemni test. Pri privilegijih in odvisnostih je ponovljiv dokaz obrambni pregled konfiguracije.

### P0 – Blokiran prijavljeni zagovor

**P0-1 · Na hosted demu ni preverjenega para PLAYER + ORGANIZER. Potrjeno stanje okolja.**

- **Dokaz in ponovitev** Odpri Vercel `/login` v zasebnem brskalniku. Oba namenska lokalna računa iz README sta dobila 400 iz Supabase Auth. Bralni pregled potrdi, da ne obstajata. Pregledani DotaOps-demo ima 0 ORGANIZER profilov in 8 samih končanih turnirjev. Širša napaka avtentikacije za veljavne račune ni dokazana. [README demo](../tutorials/run-locally.md#7-open-the-app-and-sign-in) · [Hosted logins](../how-to/hosted-demo.md#5-logins-without-a-shared-password)
- **Pričakovano, vpliv** V zagovornem okolju prijavljen organizer odpre svoj workspace, prijavljen PLAYER odpre My Team in svoj analytics. Na tem posnetku ni potrditve operativne verige. Javni del je izvedljiv.
- **Minimalna rešitev** Lastnik demo okolja pripravi oziroma identificira namenski Organizer in PLAYER račun v izoliranem demu, preveri role, oboje vpiše v zasebna navodila brez deljenih gesel. Pripravi dve ekipi in en majhen aktiven turnir. Za začetno vajo je možen namenoma pripravljen email PLAYER, če predstavitev ne potrebuje Steam prijave.
- **Ocena, odvisnost in sprejem** 0,5–1,5 dneva. Potrebuje dostop skrbnika Auth in namenski testni nabor. Dve sveži uspešni prijavi, primerne pravice, odjava in vaja od ekipne prijave do javnega rezultata na točnem deployu.

### P1 – Nujno pred celotnim zagovorom

**P1-1 · Preširok profilni SELECT in funkcijski ACL. Potrjeno v PostgreSQL katalogu.**

- **Dokaz** `profiles` ima SELECT policy `USING true` in anon table-level SELECT tudi na gaming identifikatorjih. `authenticated` ima USAGE na `private` in efektivni EXECUTE na 18 SECURITY DEFINER funkcijah, tudi refresh. V40/V41 že zapreta del public lifecycle in dostop do analitičnih pogledov. Ponovi bralni `pg_policies`, `has_table_privilege`, `has_column_privilege` in `has_function_privilege`. [V2, profil policy](../../backend/src/main/resources/db/migration/V2__professional_tournament_database.sql#L1291) · [V24](../../backend/src/main/resources/db/migration/V24__public_analytics_endpoints.sql#L1) · [V34](../../backend/src/main/resources/db/migration/V34__grant_storage_helper_access.sql#L1) · [V41](../../backend/src/main/resources/db/migration/V41__revoke_analytics_views_from_browser_roles.sql)
- **Pričakovano, vpliv** Javni minimalni DTO in ozko določena DB dovoljenja. Trenutni DB katalog dovoljuje širše branje od pogodbe in širši funkcijski EXECUTE od Storage namena. Uporabljivost zasebne sheme prek Data API ni potrjena. Tveganje prekomernega razkrivanja je releasen problem.
- **Minimalno, čas in sprejem** Dopolni #145 z novo odobreno migracijo za allowlist vsebine in izrecni funkcijski ACL. Naj bodo Storage, service/trigger klici ohranjeni. 0,5–1,5 dneva skupaj s testom. Efektivni granti in pozitivni javni/Storage tokovi naj uspejo v izoliranem cilju. [#145](https://github.com/DotaOps/DotaOps/issues/145)

**P1-2 · Znani ranljivi razponi v frontend in backend runtime odvisnostih. Potrjeno za zaklenjene različice.**

- **Dokaz** Next 16.2.6 in produkcijski npm graf imajo 1 critical, 5 high in 1 moderate. Maven OSV ima 16 prizadetih paketov od 107 pregledanih. Ponovi `npm audit --omit=dev` in OSV nad razrešenim Maven grafom. [Manifest](../../frontend/package.json#L13) · [BOM](../../backend/pom.xml#L6)
- **Pričakovano, vpliv** Javno izpostavljeni runtime naj ima podprte popravljene verzije in evidenco dejansko relevantnih preostalih opozoril. Zaznava v grafu opisuje ranljiv razpon; dejanski deploy in pogoji za sprožitev zahtevajo preverbo.
- **Minimalno, čas in sprejem** Združljiva posodobitev Next in Spring BOM oziroma konkretnih podprtih odvisnosti, brez splošne major nadgradnje. 0,5–1,5 dneva. Ponovi audit, backend/frontend teste, auth smoke in Render readiness na izbranem kandidatu. [#148](https://github.com/DotaOps/DotaOps/issues/148)

**P1-3 · Hosted demo navodila in prijavni Cypress scenarij zaostajajo za vlogo in UI. Potrjeno v kodi in prikazu.**

- **Dokaz** `docs/how-to/demo-script.md` od organizerja pričakuje Organizer Analytics. `AnalyticsPage` za ORGANIZER izpiše, da player analytics v tej vlogi ni na voljo, shell pa ga skrije iz menija. Vercel login ne prikaže Steam vstopa iz hosted navodil. Stara auth smoke primera trdo čakata `Skip`; v prejšnji reviziji sta se na tem koraku ustavila. Ponovljeni pregled potrjuje to predpostavko v trenutnem testu, Playwright pa je izmeril Auth 400. [Demo scenarij](../how-to/demo-script.md#2-organizer-3-minutes) · [Analytics role gate](../../frontend/src/components/analytics/analytics-page.tsx#L74) · [Auth smoke](../../frontend/cypress/e2e/auth-smoke.cy.ts#L11)
- **Pričakovano, vpliv** Zagovorni scenarij uporablja organizatorski workspace za turnir in PLAYER ali javne strani za analitiko. Test prijave bi moral preveriti uporabniško vlogo in stabilni po-prijavni element. Današnji scenarij bi lahko na zagovoru pričakoval neobstoječ meni.
- **Minimalno, čas in sprejem** Posodobi le segmente navodil in oba login preconditiona. Zabeleži SHA in runtime povezave Vercel/Render/Supabase. 2–5 h po P0-1. Obe vlogi prideta na pričakovano stran in demonstracija ne računa na nedosegljiv Steam oziroma Organizer Analytics.

**P1-4 · Steam lifecycle in cookie zaščita ostajata odprta, če se Steam uporablja. Statično tveganje.**

- **Dokaz** Ločena Steam in Supabase seja, izklopljen globalni CSRF in odprta issue #147. Lokalni sign-out in nastavitve sta pregledana, živa Steam logout/revocation sekvenca manjka. [SecurityConfig](../../backend/src/main/java/si/um/feri/dotaops/backend/config/SecurityConfig.java#L45) · [Frontend logout](../../frontend/src/lib/auth.ts#L428)
- **Pričakovano, vpliv** Skupna odjava konča oba kanala ter varno obravnava cookie mutacije. Za predstavitev z email računi je manjša odvisnost. Za vključeni Steam tok je release merilo.
- **Minimalno, čas in sprejem** Po potrditvi deployment originov in auth nastavitev preveri/logout uskladi ter dodaj obrambni session test. 0,5–1 dan. Steam segment šele po pozitivni vaji in preverbi poteka seje. [#147](https://github.com/DotaOps/DotaOps/issues/147)

### P2 – Priporočljivo pred zagovorom

| Ugotovitev | Dokaz, pričakovano in vpliv | Minimalni popravek, odvisnost in sprejem |
| --- | --- | --- |
| **P2-1 · Preostali `TRUNCATE` granti po V35. Potrjeno v katalogu.** | 23 relacij za anon in 25 za authenticated. Poslovni vrstični DML je odvzet. Pričakovani least privilege je ožji. Neposredna SQL dostopnost uporabnikom ni dokazana. [V35](../../backend/src/main/resources/db/migration/V35__restrict_direct_business_writes.sql#L31) | Odvzemi odvečne grante skupaj s P1-1. 1–2 h, odvisno od potrditve/CI. Ponovi katalog in ustrezne privilege teste. |
| **P2-2 · Replay ne demonstrira operativne skupine ali napredovanja. Potrjeno.** | 300 group-labeled serij brez `group_id`, 0 skupin, 854 ročnih slotov brez predhodnika. Javni Bracket je zgodovinski prikaz. | 2–4 h po P0-1 za namenski fixture z resničnimi skupinami in connected slots. En veljaven nov rezultat spremeni pravo lestvico/slot. |
| **P2-3 · Neobstoječ turnir pade v generični error. Potrjeno.** | Neposredni `/turnirji/no-such-audit-tournament` vrne 200 in JS Error. Pričakovan je jasen not-found, tako kot pri Stats. [Turnirska stran](../../frontend/src/app/turnirji/[slug]/page.tsx) | Razloči manjkajoč zapis od odpovedi backenda. 1–2 h. Ponovi neobstoječ in veljaven slug po deployu. |
| **P2-4 · Nekatere slike na katalogu in homepageu blokira izvor. Potrjeno.** | Chrome network `ERR_BLOCKED_BY_RESPONSE.NotSameOrigin` pri GosuGamers. Kartice ostanejo čitljive, manjka naslovnica. | 1–3 h za dovoljen Storage vir ali stabilen lokalni fallback. Ponovi vizualni in network smoke. |
| **P2-5 · Sočasna odobritev, match prehodi, bracket in eno aktivno članstvo. Statično tveganje.** | Koda šteje approved pred zapisom in ima ločene prehode. V19 pomaga pri advancementu. Postgres CI je zelen, v reviziji ni bilo dveh živih sočasnih operacij. [Registracijski servis](../../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/TournamentRegistrationService.java) · [Match servis](../../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/MatchManagementService.java) | 0,5 dneva obrambne izolirane verifikacije zadnjega prostega mesta in tekmovanja na istem stanju. Ob dejanski napaki ozek atomic/lock popravek ali DB unique invariant. Odvisno od testnega cilja. |
| **P2-6 · Frontend unit testi niso vključeni v CI in ne stečejo z Node 20. Potrjeno.** | `package.json` uporablja `--experimental-strip-types`. Node 20 ukaz dejansko vrne `bad option`, sedanji CI izvede le lint/type/build. | 1–3 h za dosleden Node za unit skripto, README in CI ali kompatibilen testni izvajalnik. Sprejem je `npm test` za dokumentirano verzijo in CI. [Frontend workflow](../../.github/workflows/frontend-ci.yml) · [Manifest](../../frontend/package.json#L9) |
| **P2-7 · Frontend Docker build kontekst nima izključitev. Statično tveganje ponovljivosti.** | `COPY . .` in odsotnost `.dockerignore` v checkoutu dopuščata prenos lokalne `.env.local`, `node_modules` in `.next` v builder. Docker build na umazanem checkoutu v tej reviziji ni tekel. | 1–2 h za obseg build konteksta in čist/noisy build smoke. Preveri, da JS konfiguracija pride iz gradbenih argumentov in bilde lahko ponoviš na Linux/Windows hostu. [Frontend Dockerfile](../../frontend/Dockerfile) |
| **P2-9 · Organizer UI označi format »Double elimination / playoff«, generator pa izdela single-elimination. Potrjeno neskladje v kodi.** | Izbira mapira na `best_of_three_playoff`, servis vrne nespremenljiv tip `single_elimination`. Domensko napredovanje zna uporabiti obstoječ LOSER slot, avtomatski lower-bracket generator ni v tem toku. Med možnostjo in pričakovanim žrebom je razkorak. [Izbirnik](../../frontend/src/components/organizer/organizer-shared.ts#L35) · [Generator](../../backend/src/main/java/si/um/feri/dotaops/backend/tournament/service/TournamentBracketService.java#L42) | 1–2 h za poimenovanje dejansko podprtega formata oziroma skrivanje obljube avtomatskega double elimination. V izoliranem demu preveri izbrani format in povezave. Double-elimination generator naj ostane samostojen prihodnji obseg. |
| **P2-8 · Storage in obvestila brez uporabnega hosted primera. Praktična omejitev.** | Vse namenske buckete in outbox so prazni. #156/#180 acceptance pokriva širše scenarije. | 2–4 h za en signed upload/confirm in eno in-app obvestilo po P0-1, samo če sta del prikaza. Večji cleanup in zunanji kanali ločeno. |

### P3 – Pozneje

- `.gitignore` ima v dodanem repu 36 NUL bajtov in je v Git diffu binaren. Obstoječa pravila za `.env`, `.env.local`, `target`, `.next` in Cypress slike so delovala. Pri naslednjem vzdrževanju očisti podvojene vrstice in shrani kot UTF-8. Sprejem je navaden tekstovni diff in isti `git check-ignore`.
- Pet lint opozoril v tournament adapterju, statični »Latency: 24ms« na prijavi in stare dokumentacijske reference imajo manjši vpliv. Odstrani dokazano mrtvo kodo oziroma copy ob naslednji ozki spremembi. [Login copy](../../frontend/src/components/auth/login-form.tsx)
- Draft Simulation pošlje in prikaže izračun. Pred uporabo kot zanesljiva napoved ostaja dokumentiranje dataset, leakage, kalibracije in podatkovnih omejitev. Demo game win chance je ločen model. [#34](https://github.com/DotaOps/DotaOps/issues/34) · [Game win probability](../reference/analytics-win-probability.md)

## F. GitHub Issues in pretekle iteracije

Aktualni GitHub popis ima **114 issues, 37 OPEN, 65 CLOSED completed in 12 CLOSED duplicate**. Project Board ni dostopen brez `read:project`; pregled je zato po issue telesih, vejah, PR, CI in repozitorijskih virih. PR #139 je združen, čeprav star `release-baseline.md` ohranja prejšnji zgodovinski snapshot. [Odprte](https://github.com/DotaOps/DotaOps/issues?q=is%3Aissue+is%3Aopen) · [Zaprte](https://github.com/DotaOps/DotaOps/issues?q=is%3Aissue+is%3Aclosed)

| Razred | Issue in acceptance | Stanje v trenutni reviziji |
| --- | --- | --- |
| **Nujno** | #185, čist demo, obe identiteti, brez integracijskih ostankov | Javni replay je prisoten in konsistenten. Prijavljen demo in operativni scenarij odprta. |
| **Nujno** | #145, public privacy, lifecycle in funkcijski ACL | V40/V41 sta uporabljeni. Profilni SELECT in private EXECUTE ostajata, v cilju brez draft fixture. |
| **Nujno** | #148, obravnavane high/critical v runtime in zelen regresijski suite | Oba skena zaznata prizadete verzije, popravki ostajajo odprti. |
| **Nujno ob vključitvi Steam** | #147, skupna odjava, CSRF, trusted proxy, rate limit | Dokumentirana vrzel iz E. Živi dokaz odjave obeh kanalov manjka. |
| **Priporočljivo** | #28, #32, #149, #154, #181–183 za frontend/test/doc, privacy regresije, pogodbene poti in UI | 244 unit in 24 javnih E2E že delujejo. CI unit/E2E, namenska auth testna okolja, not-found in nekateri canonical edge scenariji odprti. |
| **Priporočljivo** | #150–153 za sočasne approval/transition/bracket in DB članstvo | Delne domenske in V19 zaščite. Dokaz sočasnosti ne sledi iz zaporednih scenarijev ali trenutnih podatkov. |
| **Delno, pokaži le preverjeno** | #155, #156, #175, #178, #180 za audit, outbox, inbox, Team UI in Storage | Checkout vsebuje ustrezno osnovo, API in testne primere. Živa pot, permissions, retry in commit/confirm še brez celotnega acceptance dokaza. |
| **Implementirano, nadaljnji QA** | #140–142, baseline in scope pogodbe | Kanonični dokumenti prisotni, zgodovinski branch podatki imajo nov datum/PR. |
| **Implementirano** | #143, preprečen browser vrstični DML in Spring canonical writer | V35, efektivni granti 0 in CI testi. Preostanek `TRUNCATE` se obravnava kot najmanjše pravice. |
| **Implementirano** | #144, ORGANIZER + object scope, PLAYER + Captain scope | V36 in ciljne registracijske/role regresije. Živi sprejem dveh organizer računov ostaja za vajo. |
| **Implementirano v aktualnem checkoutu** | #146, #157, #159, requester/manager scope, linked import in durable worker | V37, controllerji, repository, lease in CI. 905 linked ready iger. Retry/worker restart na cilju ni bil sprožen. |
| **Implementirano v aktualnem checkoutu** | #162–165, #167, #169–170 za cancellation/loading, snapshot, recent, benchmarks, Compare V2, Team Analytics in advanced normalizacijo | Koda, API, testni scaffolding in delujoča live javna podmnožica. Posamična private merila brez namenske seje ostanejo nepreverjena. |
| **Odprto z obstoječo izvedbo** | #171, #173, #177, turnirska/game analitika in javne podrobnosti | Javni game/hero/team/player in povezave so dokazano uporabljivi. Širša acceptance za merge, coverage in minimalna polja ostaja ločena. |
| **Odprto in delno** | #158, #160, #161, #166, #172 | 127 herojev v bazi se ujema s providerjem po številu. Javni URL filter in normalizirane metrike potrjene. Prazni bootstrap, diagnostics, V2 hero in organizer operativna analitika niso zaključeni. |
| **Neobvezno / prihodnost** | #30, #34, #168, #174, #176, #179, #184, #186, #187 | Celotni CD/DR, napovedni model, query budget, insight feed, mail/Discord, admin konzola, observability, beta in production release. |

### Prejšnji zaključeni issues in odvisnosti

- **#1–7, #29, #35–39, #60–61** Repozitorij, infrastrukturni start, auth meje in Flyway so implementirani. Build, CI in checksum dokaz na aktualnem SHA.
- **#8–10, #23–24, #40–43, #62, #70–72** Profil in team/roster API in UI obstajata, Storage in Steam foundation v kodi. Živ dokaz za zasebne spremembe in zunanje povezovanje omejuje auth. Star opis iteracije brez permanentnega upload backenda je zgodovinski.
- **#11–16, #44–50, #56** Turnirski controllerji, generator, group in advancements testi ter public endpointi so prisotni. #13/#46 sprejem samostojnih sodniških mutacij je omejen s kasnejšo defer odločitvijo. Gledanje replay Bracketa teh meril ne razreši.
- **#17** Zaprt cross-session realtime issue. Posodabljanje javnega UI po navigaciji/filtru je potrjeno. Prijavljen samodejni tok approval in rezultat med ločenima sejama nima praktičnega dokaza.
- **#18–22, #33, #51–55** Client, normalizacija in javni agregati so dejansko dokazani s podatki in UI. Svež import, admin refresh in osebna primerjava še potrebujejo testno okolje.
- **#25–27, #31, #57–59** #25/#31 podvojena glede na #57/#59. Audit, osnovni outbox in seed implementirani. Email/Discord ostajata v #176. Javni replay je ločen od legacy demo računa.
- **#63** Prejšnja staging namera. Objavljeni Render deluje, staging izolacija, obnova in deployment sledljivost ostajajo #30.
- **Zaporedje za zaprtje glavnih tveganj** #185 → dosegljivi namenski vlogi in fixture → #28/#149 sprejemni tok. #145 zahteva regresije glede Storage in javnih podatkov, #148 ponovno testiranje istega kandidata. Noben issue med revizijo ni bil spremenjen.


## G. Minimalni zaključni načrt

| Čas na voljo | Vrstni red in okvirni čas | Pogoji za zaprtje |
| --- | --- | --- |
| **1 delovni dan** | 1. Potrdi izbrani deploy SHA, Supabase projekt in navodila (0,5–1 h). 2. Pripravi PLAYER kapetana in ORGANIZER račun za izolirani hosted demo (2–3 h). 3. Pripravi najmanjši turnir in dve primerni ekipi (1–2 h). 4. Prehodi celotni scenarij, ponovi prijavi in pripravi rezervni javni prikaz (2 h). | Če prijavljeni tok ne steče, pokaži javni 12-minutni scenarij. Preden ga predstaviš kot polni funkcionalni zagovor, odpri še P1-1/P1-2. |
| **3 delovni dnevi** | 1. Prvi dan izvedi organizatorski demo. 2. Popravi kompatibilne odvisnosti, preveri reachability in pripravi ozko ACL migracijo (1–1,5 dneva, ob odobritvi). 3. Ponovi aktualni CI, Cypress paket, obe prijavi ter zapis rezultata na istem kandidatu (0,5–1 dan). | Oba računa, zasebni operativni cikel in javni prikaz delujejo na dokumentirani reviziji. Vplivne critical/high zaznave in DB granti obravnavani. Steam samo, če je potrjen. |
| **1 teden** | 1. Izvedi tridnevni načrt. 2. V oddaljenem izoliranem demu preveri še skupine, bracket, popravek rezultata, en signed upload in outbox (0,75–1 dan). 3. Dvojno approval ter en match transition/prekinitev dela v namenskem testu (0,5–1 dan). 4. Uskladi Node/CI in dokumentacijo ter opravi celotno suho vajo (0,5 dneva). | Obnovljiv javni in operativni scenarij. Popravljene samo dokazano pomembne regresije. Širši roadmap ostane za prihodnost. |

**Sprejemni operativni scenarij**
Organizer ustvari in objavi kratek turnir. Prijavljen kapetan najde pravi turnir in odda prijavo. Organizer jo odobri ter na pripravljeni dodatni prijavi pokaže zavrnitev. Ekipe opravijo check-in, če ga izbrani format zahteva. Organizer ustvari bracket oziroma skupino, razporedi tekmo, vpiše rezultat in pokaže posledično stanje na javni strani. Ločeno preveri premalo ekip, podvojeno prijavo, neveljaven rezultat, popravek po napredovanju ter zakoniti zaključek. Drugi namenski organizer in guest sta obrambna testa scopea. Začasen skupinski fixture mora imeti dejanske group vrstice, bracket pa slot, povezan na prejšnji rezultat. To je vaja po pripravi identitet, zato izhoda tega testa danes ne štejem kot PASS.

## H. Demo računi in podatki

| Identiteta | Vloga in namen | Dejanski izid prijave |
| --- | --- | --- |
| `demo.organizer@dotaops.local` | Legacy lokalni ORGANIZER fixture, turnirji in prijave | **Testirana na Vercelu, zavrnjena s 400.** Račun ni v Authu tega projekta. |
| `demo.player1@dotaops.local` | Legacy lokalni PLAYER fixture, ekipa in analitika | **Testirana na Vercelu, zavrnjena s 400.** Račun ni v Authu tega projekta. |
| `demo.player2@dotaops.local` do `demo.player30@dotaops.local` | Dodatni playerji starega seeda | **Posamična prijava ni testirana.** V pregledanem Authu ni nobenega od teh računov. |
| Namenski hosted ORGANIZER | Lokalni legacy seed in hosted identity imata različna navodila | **Nobena uspešna prijava.** V katalogu je 0 ORGANIZER profilov. |
| Hosted PLAYER prek Steam oziroma namenska email identiteta | My Team, osebna analitika, import zgodovina | **Nobena uspešna prijava.** Steam ni viden v trenutnem login form, veljavna namenska poverilnica ni bila na voljo. |
| Obstoječi profil ADMIN | Audit in admin operacije | **Ni testiran.** Pregled omejen na count in guest gate. Globalni ADMIN ne dokazuje organizatorjevih objektnih omejitev. |
| Javni obiskovalec | Turnirji, rezultati, vse Stats strani, pregled izbranega drafta | **Preverjen praktično.** Prijava ni potrebna. |

`scripts/seed-demo.ps1` in SQL seed/verify/reset so v checkoutu kot ločen legacy tok. Aktualni hosted replay ima postopek z manifestom, cache in fingerprint kontrolami. Brez duplikatov je trenutno prebrani snapshot. Dveh novih seedov za dokaz ponovljivosti nisem izvajal zaradi dogovorjenega načina pregleda. Za javno analitiko in zgodovino so podatki dovolj bogati. Za odobritev, check-in, standings, vpis rezultata, Hero Mastery ali Compare s pravo uporabniško identiteto je treba pripraviti ciljni demo primer. [Seed](../how-to/backend-demo-seed.md) · [Hosted replay](../how-to/hosted-demo.md)

## I. Scenarij zagovora v približno 12 minutah

### Preverjeni javni scenarij

| Čas | Prikaz | Tehnična poanta |
| --- | --- | --- |
| 0:00–1:15 | Domača stran in diagram Next.js → Spring → Supabase | DotaOps združuje operativni turnir in analitiko. Poslovna pravila in zapisi gredo skozi zaledje. |
| 1:15–3:00 | Seznam turnirjev, The International 2026, zavihek Bracket, rezultat serije | Javni pogled razloči serijo, njene igre in zgodovinske playoff runde. |
| 3:00–5:00 | Odpri `/stats/matches/8960991322` | Draft, scoreboard, gold/XP timeline, win chance, laning in buildi. Win chance je interni model, predstavljen kot ocena iz časa igre. |
| 5:00–7:15 | `/stats`, spremeni sort, izberi The International 2026 in osveži. Odpri Team Liquid | Filter se shrani v URL. SQL in UI sta za konkreten team scope potrdila 21 iger, 11 zmag, 52,38 %. |
| 7:15–8:40 | Hoodwink, Team Spirit in igralec prek povezave | Pokaži konsistenten grain in uporabo javne statistike. Hoodwink globalno 404 iger in 45,54 % win rate. |
| 8:40–10:15 | Od OpenDota do PostgreSQL, diagram uvoza in stable IDs | 905 ready iger, 9.050 participant vrstic. Match ID in slot določata idempotentnost. Flyway V43 v kodi, CI in cilju. |
| 10:15–12:00 | Navigiraj do zaščitenega workspacea kot gost. Objasni vloge, RLS/grante in zaključek. | Viden guest guard, Spring uveljavlja objektne zmožnosti. Pojasni odprta acceptance merila in namenske demo vloge. |

### Prijavljeni segment po uspešni vaji

Po P0-1 zamenjaj približno tri minute javnih strani z dvema prijavljenima oknoma. PLAYER pokaže svojo ekipo in status prijave. ORGANIZER odpre `/organizator`, prikaže odobritev in rezultat pripravljene testne tekme. Nato se vrni na javni URL. Osebno analitiko pokaži z PLAYER vlogo, če je preizkušen ustrezen profil z zgodovino. Pred vajo velja zgornji javni scenarij.

### Možna vprašanja komisije

| Vprašanje | Odgovor iz aktualne implementacije |
| --- | --- |
| Zakaj Next.js, Spring Boot in Supabase? | Next loči app router in uporabniške poglede, Spring uveljavi domenski lifecycle, PostgreSQL ohrani relacije in omejitve. Supabase zagotavlja Auth in Storage. |
| Zakaj API in RLS hkrati? | Backend uveljavi objektno poslovno pravilo, granti in RLS pa zožijo površino DB vlog. V35 zapre običajni neposredni poslovni DML, V40/V41 omejita javno analitično površino. |
| Kakšna je razlika med Organizerjem in kapetanom? | ORGANIZER ima capability v konkretnem turnirju. Kapetan je funkcija PLAYER-ja z aktivnim članstvom in lastništvom ekipe. |
| Kako preprečite podvojene igre? | Stabilen Dota Match ID kot ključ igre in slot igralca v posamezni igri. Worker prevzame opravilo z lease mehanizmom in lahko nadaljuje po preteku. |
| Kako nastane javni stats? | Le dovoljen lifecycle in public application-linked igre. Normalizirane vrstice določijo grain. Skupni pogled in turnirski scope lahko vrneta različni vrednosti. |
| Kako preverite KDA ter win rate? | Povezane ready igre, znani izidi. Seštevki kills/assists/deaths, zaščiten imenovalec. Win rate je zmage deljeno z eligible igrami. Neodvisni SQL in javni API se v treh primerih ujemata. |
| Kaj če OpenDota odpove? | Klient ima timeout, omejene retryje in klasificirane napake. Uvoz nosi status in event zgodovino. Že normalizirane zgodovinske igre so podlaga javnega prikaza. |
| Ali je branje zgodovinskega bracketa dokaz napredovanja? | Javni replay potrjuje prikaz. Njegovi ročni sloti so ločeni od operativnih slotov, povezanih s prejšnjim rezultatom. Napredovanje se dokazuje na operativnem fixtureu. |
| Kaj je model v game detailu? | Win chance po minutah temelji na lastnem modelu stanja igre. Draft Simulation izbere junake pred igro in uporablja ločen model. |
| Kaj pokaže Flyway preverjanje? | Vseh 43 migracij z istimi podpisanimi checksumi v local/remote zgodovini. CI na istem commitu iz čiste baze uporabi ter validira V1–V43. |

## J. Kaj lahko ostane za prihodnji razvoj

- Email in Discord delivery, razširjeno admin orodje, staff/sodniški UX zunaj osnovnega organizer toka in celovit notification inbox.
- Napredni insight feed, Hero Analytics V2 onkraj osnovnih tabel, dodatni percentili in celovita validacija Draft Simulation. Jasni že preverjeni SQL primeri zadostujejo za prikaz jedra.
- Obsežno preoblikovanje API, sistematičen query budget, večinstančno obremenitveno testiranje, centralna opazljivost in polni produkcijski release/CD/DR.
- Preden projekt postane splošno odprt produkcijski sistem, obravnavajte P1 ACL, odvisnost in session zadolžitve ne glede na obseg zagovornega scenarija.

## K. Omejitve in sledljivost

- **Lokalno** Git SHA `65dd464` je točen in enak oddaljenemu `development`. JAR, frontend build, JS/Python/Maven testi so od tu. Maven profil ima v procesu pomnilniški H2 za obstoječe teste. Lokalnega PostgreSQL, Supabase stacka, baze v Dockerju oziroma lastnega DB seeda nisem postavljal.
- **Objavljeno** Vercel in Render sta preizkušena z običajnim brskalnikom in API zahtevami. Vsebina in funkcionalnosti se ujemajo s checkoutom. GitHub ne izkaže točnega deployment SHA za oba URL-ja. Render status ni dokaz neprekinjenega delovanja ali lastnosti pod večjo obremenitvijo.
- **Supabase** uporabljen je DotaOps-demo v načinu READ ONLY. Ni bilo novih migracij, seedov, sprememb pravic, pisanja poslovnih podatkov ali produkcijskih deployev. Prijavni poskus z obema namenskima lokalnima računoma se je končal z zavrnitvijo. Obstoječi CI zagotovi PostgreSQL integracijski in migracijski dokaz iz izoliranega CI okolja.
- **Nedostopni preizkusi** veljavna hosted prijava in logout, Steam session, uspešna registracija, polni turnirski write cikel za vse formate, organizatorjev cross-scope in zasebni Compare/Me/Hero Mastery. V UI zato niso certificirani tudi signin/access variacije, Storage upload, obvestila in replay seeding ali restart workerja. Lokalne aplikacijske migracije v remote okolje se niso izvajale.
- **Varnost** čiste odsotnosti incidenta ali vseh skrivnosti ne zagotavlja noben pregled v tej reviziji. Zaznave so po katalogu, odvisnostih, obstoječih obrambnih testih in navadnih guest zahtevah. Aktivni varnostni obhodi niso bili reproducirani.
- **GitHub** issues, CI in PR so bili dostopni. Project Board ni bil dostopen zaradi `read:project`. Poročilo vsebuje vse bistvene vire sledljivosti, pri starejših issue družinah pa so merila združena po funkcionalnosti.
- **Spremembe** prejšnji `FINAL_PROJECT_AUDIT.md` (v zgodovini gita pri `3241c59`) je ohranjen. Edina namerna sprememba v repozitoriju je novo poročilo. Buildi in testi imajo običajne ignorirane artefakte. Dodatni Node/Python/test evidence so v lokalnem temp okolju. GitHub issues, commitov in deploymentov nisem spreminjal.

## Končna odločitev in odgovori

**NO-GO danes za polni zagovor s prijavo in operativnim novim turnirjem.** **GO za javni rezervni scenarij.** Po uspešni vaji P0-1, kratki uskladitvi scenarija in obravnavi P1 je polni zagovor izvedljiv brez dodajanja večjih funkcionalnosti.

| Vprašanje | Odgovor |
| --- | --- |
| 1. Ali lahko prenehamo z dodajanjem funkcionalnosti? | **Da.** Zamrznite obseg in stabilizirajte demo. |
| 2. Ali projekt izpolnjuje osnovne zahteve? | Jedro je implementirano in precej večje od prvotnega checkouta. Javni tok je potrjen, sprejem celotnega operativnega toka na cilju ostaja potreben. |
| 3. Ali vse glavne funkcionalnosti pravilno delujejo? | Javni turnirji, stats, detajli in primer napovedi delujejo. CI pokriva poslovni backend. Prijavljenih glavnih aplikacijskih tokov na Vercelu še ni bilo mogoče uspešno prehoditi. |
| 4. Ali se lahko med zagovorom sesuje? | Največje praktično tveganje je manjkajoč prijavljeni demo, nato daljši prvi odziv in zunanji slikovni viri. Javni E2E je uspešen. |
| 5. Ali obstajajo resne varnostne težave? | Potrjeni so preširok profilni dostop in DB ACL ter neobravnavane high/critical zaznave. Konkreten produkcijski izkoristek ni bil preverjan. |
| 6. Kaj moramo nujno popraviti? | Pripravi oba namenska hosted računa, prehodi operativni scenarij, uskladi demo navodila z UI, obravnavaj ACL in critical/high. |
| 7. Kaj lahko pustimo nedokončano? | Email/Discord, širši admin, insight feed, optimizacijo za visok promet, poln CD/DR in razširjene napovedne funkcije. |
| 8. Koliko dela potrebujemo? | **En delovni dan** za demo ob potrebnem dostopu, **2–3 delovne dni** za ozke P1 popravke, preverbo in ponovljeno vajo. |
| 9. Ali imamo dovolj dobrih podatkov? | **Da za javni del.** Osem turnirjev in 905 iger ima več kot dovolj materiala. Za prijavo, check-in, skupine in napredovanje potrebujemo namenski aktivni primer. |
| 10. Ali bi ga v trenutnem stanju priporočil za zagovor? | Priporočam preverjeni javni del. Za prijavljeni operativni del najprej izpolnite P0-1. |
