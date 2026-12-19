# DotaOps 1.0 Security, Roles and Trust Boundary

> **Status:** CANONICAL za DotaOps 1.0
>
> **Velja od:** 2026-08-17
>
> **Implementacijski baseline pregleda:** veja development, commit 10a3552362e1ceccb82da8ebf0301fc0dc8ad0da

Ta dokument je avtoritativen vir za globalne vloge, object capabilities, privacy klasifikacijo in trust boundary DotaOps 1.0. Če se trenutna koda, migracija, RLS politika, grant, DTO ali starejši dokument razlikuje od te pogodbe, velja ta dokument, odstopanje pa je implementacijska vrzel iz poglavja 15.

Besede **MORA**, **NE SME** in **SAMO** so normativne. V dokumentu ni implicitnih dovoljenj: kar ni izrecno dovoljeno, je privzeto zavrnjeno.

## 1. Namen in obseg

Dokument zamrzne odločitve, ki jih potrebujejo nadaljnje security, API, RLS, storage in analytics naloge:

- globalne vloge DotaOps 1.0;
- Captain kot capability konkretne ekipe;
- obe trenutni authentication poti in skupni application identity;
- object-level authorization za pomembne poslovne objekte;
- odgovornosti Browser/Next.js, Supabase Auth, Spring Boot, PostgreSQL/RLS in Supabase Storage;
- izčrpen seznam dovoljenih neposrednih Supabase poti;
- role/capability in privacy matriko;
- minimal-disclosure pravila za public API;
- authorization mejo analitike.

Dokument ne spreminja produkcijske kode in ne trdi, da so vse zapisane zahteve že implementirane. Podrobna analytics source, filter in lifecycle semantika sodi v nalogo 03; ta dokument zanjo že določa varnostno mejo. Podrobni dovoljeni prehodi posameznih state machineov ostanejo v domenskih API pogodbah, vendar ne morejo razširiti tukaj določenega object scope-a.

## 2. DotaOps 1.0 globalne vloge

DotaOps 1.0 ima natanko tri persistirane globalne profilne vloge:

| Globalna vloga | Namen | Osnovni scope |
|---|---|---|
| **PLAYER** | Igralčev profil, ekipe in osebna analitika | Self scope; member scope; Captain capability, kadar je igralec captain konkretne ekipe |
| **ORGANIZER** | Ustvarjanje in upravljanje turnirjev | Ustvari turnir; zasebne podatke in mutacije dobi samo za turnir, ki ga dejansko upravlja |
| **ADMIN** | Varnostno in operativno upravljanje platforme | Globalni administrativni scope prek eksplicitnih, namensko zaščitenih backend tokov |

**Unauthenticated** je stanje neprijavljenega obiskovalca, ne globalna vloga. Tehnični enum **VISITOR** je lahko fallback v kodi, vendar ni persistirana produktna vloga DotaOps 1.0.

Vloge niso implicitna hierarhija. **ORGANIZER** ne podeduje Player ali Captain pravic. **ADMIN** uporablja eksplicitne admin override-e; dejanja se ne smejo zanašati na naključno dedovanje Spring authorities ali na client-side role gate.

PLAYER in ORGANIZER sta dovoljeni uporabniški izbiri, vendar se ORGANIZER sme persistirati šele prek izrecnega, validiranega Spring Boot profile-provisioning requesta v avtenticirani seji. Signup metadata lahko prenese samo onboarding željo; samodejni DB/backend provisioning in frontend fallback ustvarita oziroma prikažeta PLAYER ter iz metadata ne dodelita globalne vloge. Trenutni email-confirmation signup brez takojšnje seje zato varno ostane PLAYER, dokler ločen post-confirm onboarding tok ponovno ne zbere izrecne izbire; ta UX follow-up ni authorization izjema. ADMIN se ne sme samodejno dodeliti iz browser inputa, JWT user metadata ali signup payload-a; dodeli se samo prek zaupanja vrednega, auditiranega administrativnega toka. Po provisioningu je avtoritativen vir vloge application profil v PostgreSQL, ne Supabase user metadata in ne frontend stanje.

**REFEREE** in **ANALYST** sta dodelitvi v `tournament_staff` za posamezen turnir. Dodelitev velja za profil z aplikacijsko vlogo ORGANIZER. Spring Boot preveri dodelitev pri vsaki zaščiteni operaciji.

## 3. Captain in object capabilities

**CAPTAIN ni globalna profilna vloga.** Je relationship uporabnika do ene konkretne ekipe:

> PLAYER + teams.captain_profile_id = actor.profile_id + aktivna ekipa = Captain capability za to ekipo

Trenutni podatkovni model capability pravilno predstavlja z **teams.captain_profile_id**. V30 je ob migraciji backfillal oziroma reaktiviral team_members članstvo takratnih captain profilov; trajni DB invariant aktivnega članstva še ni zagotovljen. **team_members.member_role** opisuje igralno pozicijo, na primer carry ali support, in ni authorization vloga.

Canonical pravila:

- ekipa ima največ enega trenutnega captain profila;
- Captain capability velja samo za navedeno, nedisbandano ekipo;
- capability ne velja za drugo ekipo in ne podeli tournament ali admin pravic;
- captain mora biti PLAYER in aktiven član svoje ekipe;
- capability preneha ob veljavnem prenosu captainstva, disbandu ekipe ali drugi transakciji, ki razmerje zakonito odstrani;
- prenos captainstva, leave in disband so Spring Boot workflowi, ne neposredne spremembe captain_profile_id ali membership vrstic;
- ADMIN lahko izvede izrecno administrativno intervencijo, vendar s tem ne postane Captain.

Enak vzorec velja za druge object capabilities. Tournament owner in tournament_staff owner/organizer sta relationshipa do konkretnega turnirja, ne novi globalni vlogi.

## 4. Authentication model

Authentication odgovarja na vprašanje: **Kdo je uporabnik?**

### Supabase Auth pot

1. Browser uporablja Supabase Auth za registration, login in session lifecycle.
2. Browser pošlje Supabase access token Spring Boot API-ju kot Bearer JWT.
3. Spring preveri dovoljeni podpisni algoritem, podpis, issuer, audience, časovno veljavnost in UUID subject.
4. Spring po auth user ID-ju naloži DotaOps application profil iz PostgreSQL.
5. Globalna vloga in profile ID iz baze tvorita application actorja.

Supabase user metadata je neavtoritativen onboarding input. Lahko izrazi želeno PLAYER ali ORGANIZER vlogo, ki jo mora potrditi izrecni validirani application request, ne sme pa sama podeliti ORGANIZER, ADMIN, Captain ali object capability pravic. Če application profila še ni, implicitni provisioning in UI fallback uporabita PLAYER.

### Steam pot

1. Browser začne Steam OpenID tok na Spring Boot endpointu.
2. Spring ustvari in enkratno porabi login state ter pri Steamu preveri callback.
3. Validirana Steam identiteta se poveže z obstoječim ali novim DotaOps application profilom in zapisom external account.
4. Spring izda podpisan HttpOnly Steam session cookie.
5. Ob requestu Spring preveri cookie in po profile ID-ju naloži isti application profil in isto DB-vlogo kot pri Supabase poti.

Steam-only profil lahko nima Supabase auth_user_id. Object ownership se zato v aplikacijski domeni vedno opira na application **profileId**, kadar je ta na voljo, ne izključno na auth user ID.

Obe poti se zaključita z istim konceptom:

> verified identity → DotaOps application profile → DB global role → object capabilities

Frontend role state, query parametri, skrita navigacija in route shell so samo UX. Ne predstavljajo authentication ali authorization dokaza.

## 5. Authorization model

Authorization odgovarja na vprašanje: **Kaj sme ta actor narediti s tem konkretnim objektom v trenutnem stanju?**

Canonical odločitev je:

> verified authentication + DB global role + object ownership/capability + lifecycle/action rule = authorization

Za vsak protected request veljajo naslednja pravila:

1. Spring iz verificirane seje ustvari actorja in zahteva DotaOps profil, kadar operacija potrebuje profile scope.
2. Vse ID-je, profile ID-je, team ID-je, tournament ID-je, import ID-je in Storage poti iz browserja obravnava kot nepreverjen input.
3. Spring strežniško naloži objekt in njegove relacije ter preveri globalno vlogo in zahtevan object scope.
4. Spring preveri dovoljeni lifecycle prehod, input, invariant in transakcijske pogoje.
5. Šele nato repository izvede namensko poizvedbo ali mutacijo.
6. PostgreSQL constraints, grants in RLS isti scope dodatno omejijo kot defense-in-depth.

Sama globalna vloga ni dovolj:

- PLAYER ureja samo svoj profil;
- PLAYER s Captain capabilityjem upravlja roster samo svoje ekipe;
- ORGANIZER upravlja samo turnir, pri katerem je organizer_profile_id ali ima eksplicitno tournament_staff owner/organizer relacijo;
- ADMIN ima globalni administrativni scope samo prek eksplicitnega backend/admin toka.

Privzeta odločitev je deny. Client-side preverjanje nikoli ne nadomesti backend preverjanja, uspešen RLS check pa nikoli ne nadomesti business state machinea.

## 6. Trust boundary

~~~mermaid
flowchart LR
  subgraph Client["Nezaupanja vredna client meja"]
    Browser["Browser / Next.js"]
  end

  subgraph Identity["Identity ponudniki"]
    SupabaseAuth["Supabase Auth"]
    Steam["Steam OpenID"]
  end

  subgraph Application["Zaupanja vredna aplikacijska meja"]
    Spring["Spring Boot API"]
  end

  subgraph Data["Podatkovna meja"]
    Postgres["PostgreSQL / Supabase DB<br/>constraints + grants + RLS"]
    Storage["Supabase Storage"]
  end

  Browser -->|"registration, login, session, refresh, logout"| SupabaseAuth
  Browser -->|"Steam redirect"| Steam
  Steam -->|"verificiran callback"| Spring
  Browser -->|"Bearer JWT ali podpisan Steam cookie<br/>application/business API"| Spring
  Spring -->|"authentication context, authorization,<br/>validation, workflow, transaction"| Postgres
  Spring -->|"authorize in izdaj/validiraj točen storage intent"| Storage
  Browser -.->|"backend-issued signed URL<br/>ali read-only javni asset"| Storage
~~~

Trust-boundary pravila:

- Browser/Next.js je nezaupanja vreden. Ne sme hraniti service-role ključa ali odločati o končnih dovoljenjih.
- Supabase publishable/anon ključ identificira javnega odjemalca; ni skrivnost in sam po sebi ni authorization.
- Supabase Auth je authority za Supabase auth/session lifecycle. Spring je authority za validacijo Bearer tokena v application API-ju in za Steam OpenID/session pot.
- Spring Boot je edina application/business API meja.
- PostgreSQL in RLS sta zadnja podatkovna zaščita in ne izvajata namesto Springa kompleksnih workflowov.
- Storage sprejme byte stream samo v okviru natančno omejenega, predhodno avtoriziranega toka.
- Server-side DB in service-role credentials nikoli ne prečkajo trusted application meje.

## 7. Spring Boot in Supabase odgovornosti

| Komponenta | MORA | NE SME |
|---|---|---|
| Browser / Next.js | Upravljati UI, poslati Bearer token ali Steam cookie, zbirati input, obravnavati 401/403, uporabiti izdani signed URL | Odločati o object authorization; zaupati lastnim role/capability booleanom; neposredno mutirati poslovne tabele |
| Supabase Auth | Registration/login/session/refresh/logout; izdaja in preklic Supabase auth tokenov | Biti vir DotaOps object capabilities ali ADMIN pravice iz user metadata |
| Spring Boot | Identity mapping; DB role lookup; application in object authorization; validacija; state transitions; transakcije; audit context; minimalni DTO-ji; issuance in confirm Storage operacij | Prenesti business odločitev na frontend ali RLS; vrniti base-row podatke samo zato, ker jih repository lahko prebere |
| PostgreSQL / RLS | Constraints; referenčna integriteta; najmanjši granti; row/column defense-in-depth; varna pomoč Spring transakcijam | Predstavljati primarni business API; dovoliti obhod Spring workflowa; zamenjati service-level authorization |
| Supabase Storage | Shraniti objekte; uveljaviti bucket/path/operation omejitve; podpreti kratkožive signed operacije | Sprejeti poljubno business pot ali dovoliti browserju zapis DB reference |

**Vse poslovne mutacije aplikacijskih tabel MORAJO iti skozi Spring Boot.** To vključuje profile z business pravili, teams, memberships, invitations, join requests, manual players, tournaments, registrations, staff, groups, bracket, matches, results, imports, heroes, notifications, audit zapise in admin maintenance.

Backend mora uporabljati najmanj privilegirano strežniško DB identiteto. Tudi kadar trenutna JDBC identiteta tehnično obide RLS, mora Spring pred repository klicem uveljaviti isto ali strožjo application pogodbo.

Migracije RLS vključijo na aplikacijskih tabelah in več javnih analytics viewov uporablja security-invoker. V35 je browser Data API vlogam odvzel business DML, V36 pa utrdi Organizer/Captain object in sensitive-state politike kot defense-in-depth. V41 vlogama `anon` in `authenticated` odvzame vse pravice nad viewi `v_*` in `public_match_import_status` ter nad materialized viewi `mv_*`; bere jih samo backend (§8.3). Public read/minimal-disclosure in sistematični funkcijski ACL-i iz poglavja 15 ostajajo ločeni dolg naloge 06.

## 8. Neposredna uporaba Supabase

Naslednji seznam je izčrpen allowlist neposredne uporabe Supabase iz Browser/Next.js v DotaOps 1.0.

### 8.1 Dovoljeno: Supabase Auth

- registration/sign-up;
- login/sign-in;
- getUser, getSession in getClaims za auth/session stanje;
- samodejni ali eksplicitni refresh session;
- logout/sign-out in auth-session lifecycle;
- pridobitev veljavnega access tokena, ki se nato pošlje Spring Boot API-ju.

### 8.2 Dovoljeno: nadzorovan Supabase Storage

- read-only dostop do objekta, ki je izrecno klasificiran kot PUBLIC in objavljen na canonical javni poti;
- download zasebnega objekta samo z ustrezno avtoriziranim, časovno omejenim signed URL-jem;
- upload byte streama samo z backend-issued, kratkoživim signed URL/tokenom za točen bucket, path, object type in operacijo;
- confirm izključno prek Spring Boot, ki ponovno preveri actorja, object ownership, canonical path, obstoj objekta, dejansko velikost, content type in vsebino, preden zapiše DB referenco.

Browser ne sme dobiti service-role ključa. Oznaka public bucket sama po sebi ne odobri write-a; pomeni samo, da je objavljen objekt namerno javen za branje. Vsak write še vedno potrebuje canonical signed tok.

### 8.3 Ni dovoljeno kot canonical frontend pot

- neposreden Supabase Data API SELECT nad application tabelami ali viewi;
- neposreden INSERT, UPDATE, DELETE ali UPSERT nad application tabelami;
- neposredna GraphQL business poizvedba ali mutacija;
- neposreden RPC klic application ali private funkcije;
- neposreden Realtime subscription nad zasebnimi application vrsticami;
- neposreden analytics, import, notification ali audit dostop;
- splošen Storage SDK write, četudi trenutni path RLS tak zapis dopušča;
- zapis avatar_url, logo_url, banner_url ali njihovega patha mimo backend confirma.

Frontend profile read, create in update po nalogi 04 uporabljajo `GET`, `POST` oziroma `PATCH /api/me/profile`; aktivnega `.from(...)` business Data API klica v frontendu ni več. DB SELECT/privacy površina, public DTO-ji in read granti ostajajo predmet naloge 06.

Trenutna kombinacija legacy multipart uploadov, neposrednih Storage RLS write zmožnosti in nepopolnega signed confirma je **MIGRATION REQUIRED — naloga 41**. Signed upload je canonical smer; legacy tok ni dovoljena arhitekturna izjema.

Server-side Spring uporaba Supabase DB, Auth admin ali Storage service credentials ni neposredna client uporaba. Mora ostati na trusted meji, biti najmanj privilegirana in vezana na backend authorization.

### 8.4 Implementirano DB privilege dno po nalogi 04

V35 uveljavi naslednjo minimalno mejo:

- `PUBLIC`, `anon` in `authenticated` nimajo `INSERT`, `UPDATE` ali `DELETE` nad 23 aplikacijskimi business tabelami iz migracije;
- odstranjeni so tudi prejšnji column-level profile `INSERT`/`UPDATE` in notification read-marker `UPDATE` granti;
- browser vlogam niso dovoljene public-schema sequence pravice, prihodnje tabele in sequence migracijskega ownerja pa so za browser write opt-in;
- obstoječi SELECT granti namenoma niso spremenjeni; njihovo minimal disclosure in public/private pravilnost rešuje naloga 06;
- RLS ostaja vključeno in politike niso odstranjene, čeprav browser brez osnovnega DML granta ne more doseči njihove write veje;
- Spring JDBC uporablja strežniški `SUPABASE_DB_USER` (lokalni default `postgres`, hosted konfiguracija pooler oblike `postgres.<projectRef>`), ne Data API vloge `anon` ali `authenticated`; credential ne sme prečkati backend meje;
- `service_role` pravice in Auth/Storage objekti niso odvzeti. Service-role ključ ostaja samo backend Storage credential.

Edini namenoma ohranjeni neposredni Supabase mehanizmi so allowlist iz poglavij 8.1 in 8.2. Storage object write politike ter `private` function ACL hardening niso izjema od business-table pravila, temveč ločena scope-a nalog 41 oziroma 06.

### 8.5 Implementirana object-capability meja po nalogi 05

V36 in pripadajoča Spring authorization pravila uveljavijo naslednjo mejo:

- Tournament manage capability je `ADMIN` ali pa hkrati globalni `ORGANIZER` in `tournaments.organizer_profile_id` oziroma eksplicitna `tournament_staff` relacija `owner`/`organizer` za isti turnir. Sama organizer vloga ali sama staff vrstica ne zadostujeta.
- Captain capability je hkrati globalni `PLAYER`, `teams.captain_profile_id = actor.profile_id`, aktivno članstvo brez `left_at` in nedisbandana konkretna ekipa. Enaka capability se uporablja za dovoljene team Storage poti.
- Admin override je povsod izrecen; globalni `is_organizer_or_admin` shortcut ni del aktivnega policy modela.
- Neposredne captain politike ne izražajo pravice do transferja lastništva, protected membership mutacij ali organizerjevega registration statusa. Ti prehodi ostanejo Spring Boot workflowi.
- Implicitni profilni provisioning in frontend fallback ignorirata role metadata ter uporabita PLAYER. Izrecna PLAYER/ORGANIZER izbira ostane validiran onboarding request v avtenticirani seji; email-confirmation varianta brez takojšnje seje potrebuje še varen post-confirm UX korak in do takrat ostane PLAYER.
- Samostojni import (`POST /api/match-imports`) Spring dovoljuje samo eksplicitnemu ADMIN-u. Povezan import (#157, `/api/organizer/matches/{matchId}/games`) in retry povezanega importa dovoljuje tudi globalnemu ORGANIZER-ju z manage capabilityjem za turnir tekme; drugim vrne retry 404. RLS globalnega Organizer bypassa nima.
- Uvoz lastnih tekem (`POST /api/me/match-imports/recent`) in seznam lastnih importov (`GET /api/me/match-imports`) dovoljuje Spring samo vlogi PLAYER. Backend vzame OpenDota account iz profila klicatelja (nikoli iz zahteve), zato igralec ne more uvoziti tujega računa. Seznam vrne samo importe, ki jih je zahteval igralec, in importe, v katerih je igralec povezan z vrstico igralca (enako pravilo kot branje importa). Rate limit: 3 zahteve na igralca v 10 minutah in skupni limit na IP. Napako OpenDote backend vrne kot 503 `PROVIDER_UNAVAILABLE` brez podrobnosti ponudnika.
- Team Analytics V1 (`GET /api/teams/{teamId}/analytics`) in team benchmarki: PLAYER vidi samo ekipo, katere aktivni član ali kapetan je; ADMIN vidi ekipo samo z obveznim `tournamentId` in samo igre tega turnirja. Spring pusti endpoint vlogama PLAYER in ADMIN, članstvo preveri `TeamAnalyticsService`. Standalone igre nikoli ne štejejo za ekipo.
- ORGANIZER od 6. 12. 2026 nima analitike, ker vodi turnirje in ni igralec: Spring mu vrne `403` na `/api/teams/*/analytics`, `/api/teams/*/benchmarks`, `/api/analytics/compare/**`, `/api/organizer/analytics` in `/api/organizer/tournaments/*/analytics`, servisi pa ga zavrnejo še enkrat. Javne statistike (`/api/public/**`) ostanejo odprte vsem, lookupi z imeni turnirjev in igralcev pa organizerju ostanejo.

V36 ne vrne nobenega browser business DML granta. Vseh 23 poslovnih tabel ostane pod RLS, V35 `PUBLIC`/`anon`/`authenticated` DML invariant pa ostane avtoritativen.

## 9. Role in capability matrika

Matrika je normativna. Kjer endpoint še ne obstaja, zamrzne njegov prihodnji authorization scope in ne trdi, da je funkcionalnost že implementirana. **Javno** vedno pomeni minimalni DTO in dovoljen lifecycle, ne celotne DB vrstice.

### 9.1 Profiles in external accounts

| Operacija | Unauthenticated | PLAYER | PLAYER + Captain | ORGANIZER | ADMIN |
|---|---|---|---|---|---|
| Public profile read | DA — public DTO | DA — public DTO | DA — public DTO | DA — public DTO | DA — public DTO |
| Own full profile read | NE | DA — self | DA — self | DA — self | DA — self |
| Own profile edit | NE | DA — self, prek Springa | DA — self, prek Springa | DA — self, prek Springa | DA — self ali eksplicitni admin tok |
| Other private profile | NE | NE | NE | NE | DA — namenski, auditiran admin/support scope |
| Own external accounts | NE | DA — read/link/unlink/sync prek Springa | Enako | DA — self | DA — self |
| Other users' external accounts | NE | NE | NE | NE | Samo namenski, auditiran support/security scope; nikoli credential ali session skrivnosti |
| Global role change | NE | NE | NE | NE | DA — eksplicitni, auditiran user/role admin tok; nikoli iz client metadata |

### 9.2 Teams, roster in membership

| Operacija | Unauthenticated | PLAYER | PLAYER + Captain | ORGANIZER | ADMIN |
|---|---|---|---|---|---|
| View public team | DA — aktivna public projekcija | DA | DA | DA | DA |
| View public active roster | DA — samo javna identiteta/playing role | DA | DA | DA | DA |
| View member-private team data | NE | DA — samo kot aktiven član | DA — lastna ekipa | NE, razen posebej avtoriziran tournament projection | DA — eksplicitni admin scope |
| Create team | NE | DA — če ni v konfliktu z aktivnim team invariantom; creator postane captain | NE za dodatno ekipo, dokler capability traja | NE | DA — namenski admin tok |
| Edit team | NE | NE | DA — samo lastna aktivna ekipa | NE | DA — eksplicitni override |
| Delete/disband team | NE | NE | DA — lastna ekipa in dovoljen workflow | NE | DA — eksplicitni override |
| Own invitations | NE | DA — samo kjer je actor invitee | Enako, ob upoštevanju membership invarianta | NE | DA — operativni scope |
| Accept/decline own invitation | NE | DA — self in dovoljen workflow | Samo če membership invariant to dopušča | NE | DA — izjemni admin tok |
| Own join requests | NE | DA — create/read/cancel self | Samo če membership invariant to dopušča | NE | DA — operativni scope |
| Team invitation management | NE | NE | DA — create/list/cancel samo za lastno ekipo | NE | DA — eksplicitni override |
| Team join-request review | NE | NE | DA — accept/decline samo za lastno ekipo | NE | DA — eksplicitni override |
| Member/playing-role management | NE | NE; član lahko zapusti samo sebe | DA — add/update/deactivate lastne ekipe skozi capacity/invitation pravila | NE | DA — eksplicitni override |
| Manual players | Javno samo sanitizirana identiteta, če je objavljena | Member-private read svoje ekipe | DA — manage lastne ekipe; note ostane private | Sanitiziran public projection; note samo v private registration contextu managed tournamenta | DA — eksplicitni scope |
| Captain transfer | NE | NE | DA — lastna ekipa, na upravičenega aktivnega PLAYER člana, transakcijsko | NE | DA — izjemni auditirani tok |
| Leave team | NE | DA — samo lastno članstvo | Ne neposredno; najprej veljaven transfer ali disband | NE | DA — izjemni tok |

### 9.3 Tournaments, registrations, structure in matches

| Operacija | Unauthenticated | PLAYER | PLAYER + Captain | ORGANIZER | ADMIN |
|---|---|---|---|---|---|
| Public tournament view | DA — is_public in registration/published/live/finished | DA | DA | DA | DA |
| Private/draft tournament view | NE | Samo dovoljen team/registration projection | Enako za lastno registrirano ekipo | DA — upravljavec ali izrecno dodeljeni sodnik oziroma analitik | DA — globalni admin scope |
| Create tournament | NE | NE | NE | DA — postane manager ustvarjenega turnirja | DA — eksplicitni admin tok |
| Edit/publish/archive tournament | NE | NE | NE | DA — samo organizer ownership ali owner/organizer staff capability | DA — globalni override |
| Tournament staff read/manage | NE | NE | NE | DA — za upravljani turnir lahko dodeli ali odvzame organizer, referee ali analyst; lastništvo je zaščiteno | DA — globalni, auditirani override |
| Register team | NE | NE | DA — samo lastna ekipa, odprt registration lifecycle in veljaven roster | NE, ne sme impersonirati captain-a | DA — izjemni backend tok |
| Cancel/withdraw registration | NE | NE | DA — samo lastna ekipa in dovoljen pred-lock lifecycle | NE; manager uporablja review/reject workflow | DA — izjemni backend tok |
| Read own-team registration | NE | DA — kot aktiven član, sanitiziran team scope | DA — lastna ekipa, tudi captain-private kontaktni podatki | Samo če upravlja povezani turnir | DA |
| Approve/reject/waitlist | NE | NE | NE | DA — samo managed tournament | DA |
| Potrditev prisotnosti (check-in) | NE | NE | NE | DA — samo za turnir, ki ga upravlja | DA |
| Public groups/standings/bracket | DA — samo public lifecycle | DA | DA | DA | DA |
| Manage groups/standings/bracket | NE | NE | NE | DA — samo managed tournament | DA |
| Public match schedule/result | DA — samo public tournament lifecycle in minimalni DTO | DA | DA | DA | DA |
| Schedule/start/cancel/result/finish match | NE | NE | NE | DA — samo pri upravljanem turnirju ali izrecni dodelitvi referee | DA |

Tournament_staff **owner** in **organizer** podelita upravljanje turnirja profilu z aplikacijsko vlogo ORGANIZER. Vloga referee dovoljuje delo s tekmami in pripadajočimi uvozi. Vloga analyst dovoljuje branje analitike dodeljenega turnirja. Dodelitve se beležijo v revizijski dnevnik. Omejitve neposrednih zapisov prek Supabase Data API iz V35 ostajajo v veljavi.

### 9.4 OpenDota in analytics

| Operacija | Unauthenticated | PLAYER | PLAYER + Captain | ORGANIZER | ADMIN |
|---|---|---|---|---|---|
| Hero catalog read | DA — public reference fields | DA | DA | DA | DA |
| Personal/profile-anchored import create | NE | DA — samo za svoj profile context, kadar endpoint to podpira | Enako | NE | DA |
| Tournament/match import create | NE | NE | NE samo zaradi Captain capabilityja | DA — samo tekma upravljanega turnirja ali turnirja z dodelitvijo referee | DA |
| Import status/events | NE, razen posebej sanitiziran public match status | DA — samo self-requested/profile-anchored import | Enako; team scope sam ne razširi zgodovine | DA — uvozi tekem upravljanega turnirja ali turnirja z dodelitvijo referee | DA |
| Import retry | NE | DA — samo svoj import in enak ali strožji scope kot create/read | Enako | DA — uvozi tekem upravljanega turnirja ali turnirja z dodelitvijo referee | DA |
| Raw import diagnostics/payload | NE | NE; dobi le sanitiziran status/error code | NE | NE; dobi le potrebni managed status | DA — operativni, auditiran scope |
| Personal Analytics | NE | DA — self | DA — self | NE | Samo namenski, auditiran admin/support scope |
| Hero Mastery | NE | DA — self/private | DA — self/private | NE | Samo namenski, auditiran admin/support scope |
| Player Compare | Samo izrecno public podatki | DA — katerakoli dva igralca nad public turnirskimi igrami; soigralca dodatno nad igrami skupne ekipe | Enako; teammate relation ne odpre all-history | NE (od 6. 12. 2026) | DA — namenski auditiran scope |
| Protected Team Analytics | NE | DA — active member svoje ekipe | DA — lastna ekipa | NE (od 6. 12. 2026) | DA |
| Public Team Analytics | DA — agregati iz public-eligible tekem | DA | DA | DA | DA |
| Tournament Analytics | DA — public endpoint/public lifecycle | DA — public | DA — public oziroma dovoljen registered-team projection | DA — public ali z izrecno dodelitvijo analyst za izbrani turnir | DA |
| Organizer Analytics | NE | NE | NE | NE (od 6. 12. 2026) | DA — globalni admin scope |
| Public Analytics | DA — samo public lifecycle in privacy-approved source | DA | DA | DA | DA |
| Analytics refresh/maintenance | NE | NE | NE | NE | DA — namenski backend/admin endpoint |

### 9.5 Notifications, Storage, audit in administration

| Operacija | Unauthenticated | PLAYER | PLAYER + Captain | ORGANIZER | ADMIN |
|---|---|---|---|---|---|
| Own notifications | NE | DA — samo recipient self; read/mark-read prek Springa | Enako | DA — samo own notifications | DA — own notifications |
| Notification processing/diagnostics | NE | NE | NE | NE | DA — outbox, retry/error in provider diagnostics |
| Public profile/team/tournament media read | DA — samo objavljeni public asset | DA | DA | DA | DA |
| Own profile media upload/confirm | NE | DA — self signed flow | DA — self signed flow | DA — self signed flow | DA — self ali namenski admin tok |
| Team media upload/confirm | NE | NE | DA — lastna ekipa, signed flow | NE | DA — namenski admin tok |
| Tournament media upload/confirm | NE | NE | NE | DA — samo managed tournament, signed flow | DA |
| Private media download | NE | Samo objekt, za katerega ima read scope, s signed URL | Enako | Samo managed object | DA — namenski operativni scope |
| Read audit | NE | NE | NE | NE | DA — sanitiziran, paginiran admin endpoint |
| Raw/operational audit access | NE | NE | NE | NE | DA — strogo omejen, auditiran operativni scope |
| Hero sync | NE | NE | NE | NE | DA |
| Operational maintenance | NE | NE | NE | NE | DA — namenski endpoint/job |
| User/role administration | NE | NE | NE | NE | DA — explicitno, auditirano, brez client metadata |

## 10. Object-level authorization

| Objekt | Canonical read odločitev | Canonical mutation odločitev |
|---|---|---|
| **Profile** | Public minimal DTO; self full DTO; drugi private samo admin/support | Self za dovoljena polja; role/security spremembe samo admin |
| **Team** | Public active projection; private data za aktivnega člana; admin | PLAYER + actor.profileId = captain_profile_id za lastno aktivno ekipo; admin override |
| **Tournament** | Public samo po public lifecycle; manager vidi managed object | ORGANIZER + organizer ownership ali tournament_staff owner/organizer relation; admin |
| **Registration** | Public samo sanitiziran approved projection; team/member/captain in manager dobijo ustrezen private scope | Kapetan prijavi svojo ekipo. Organizator turnirja ali administrator pregleda prijavo in potrdi prisotnost. |
| **Match** | Public minimal schedule/result samo prek public tournament lifecycle; manager private | Podeduje manage capability iz povezanega tournament_id; admin |
| **MatchImport** | Requester/self profile ali manager povezanega match/tournamenta; public le izrecno sanitiziran status | Enak ali strožji scope kot read/create; poljubni import ID nikoli ni dovoljenje |
| **Notification** | recipient_profile_id = actor.profileId; admin diagnostics | Recipient samo dovoljeni read marker prek Springa; processing/admin samo admin |
| **Storage object** | Public asset ali signed read po object scope-u | Profile owner, team captain ali tournament manager za canonical path; admin; vedno backend issuance/confirm |
| **Protected Analytics** | Self, active member ali namenski admin scope glede na tip; ORGANIZER nič (od 6. 12. 2026) | Analytics maintenance samo admin; filtri ne smejo razširiti actorjevega osnovnega scope-a |

Povezani ID se vedno razreši strežniško. Na primer match import mora strežniško določiti requesterja, profile, match, match_game in tournament; browser ne sme zamenjati ID-ja in s tem pridobiti širšega dostopa.

Authorization ni samo row ownership. Vključuje tudi dovoljeno akcijo in stanje. Captain, ki sme videti registration svoje ekipe, zato ne sme neposredno nastaviti statusa approved; organizer, ki sme pregledati registration, ne sme impersonirati captain cancellation toka.

## 11. Privacy in klasifikacija podatkov

### 11.1 Klasifikacijske ravni

| Razred | Pomen |
|---|---|
| **PUBLIC** | Podatek sme dobiti neprijavljen uporabnik prek namenskega minimalnega DTO-ja in dovoljenega lifecycle-a |
| **AUTHENTICATED / PRIVATE** | Podatek zahteva prijavo in dodatni self/object razlog; nikoli ne pomeni vsi authenticated |
| **OWNER / MEMBER / MANAGER** | Podatek zahteva dokazano lastništvo, aktivno članstvo, Captain ali tournament manage capability |
| **ADMIN ONLY** | Varnostni, operativni, diagnostični ali globalno občutljiv podatek prek namenskega admin toka |

### 11.2 Podatkovna matrika

| Domena | PUBLIC | AUTHENTICATED / OWNER / MEMBER / MANAGER | ADMIN ONLY oziroma interno |
|---|---|---|---|
| Profiles | id, nickname, displayName, avatarUrl, bio, countryCode | Own full profile in editabilna polja | auth_user_id, zasebni email, role-change audit, security metadata, sync failure operativa |
| Gaming identifiers | V generičnem public profile DTO-ju niso javni | steam_id64, OpenDota account ID in provider link so owner-private | Provider raw metadata, povezovalna diagnostika, anti-abuse podatki |
| External accounts | Ni public vrstice | Owner: provider, varni display handle/link state in sync status, če jih UI potrebuje | Credential/session/token/secret, raw provider payload, notranje napake; support dostop auditiran |
| Teams | Aktivna ekipa: id, name, tag, slug, region, logo/banner, description, javni captain display | Active member data, invitations, join requests, membership history, interne nastavitve | created_by auth ID, storage path operativa, security/audit podatki |
| Team roster | Samo aktivni sanitizirani člani: public profile identity in playing role | Inactive/left history; invitation email/message; join-request message/resolution | Abuse/operational metadata |
| Manual players | Display name/nickname samo, kadar je udeleženec namenoma v public roster/tournament projekciji | **note je vedno private** za captain-a in relevantnega tournament managerja | Operativni/audit podatki |
| Tournaments | is_public = true in status registration, published, live ali finished; minimalna vsebina, pravila, urnik, format, javne povezave | Draft/private/archive, polne settings, staff, manager workflow | Internal metadata, audit in security operativa |
| Registrations | Samo approved team identity, seed po objavi javnega bracketa ter sanitiziran roster snapshot | Captain/team member summary; manager full application; check-in status, contact_email, application message, metadata, reviewer podatki in notes niso public | Raw audit, abuse in operational metadata |
| Groups/bracket/standings | Struktura in rezultati public-eligible turnirja | Draft structure in manager controls | Lock/concurrency/audit operativa |
| Matches/match games | Public schedule, teams, status, score, winner in varni normalizirani statistični podatki; javna stran odločene igre `/stats/matches/{dotaMatchId}` (scoreboard, draft, napredne metrike, časovnica) | Manager notes, cancellation reason, private setup, import linkage/status | raw_summary/raw_response, provider payload, notranji error in diagnostics |
| Match imports/events | Le izrecno sanitiziran public match status/error code, če endpoint to potrebuje | Requester ali manager: status, timestamps in varno sporočilo | requested_by kadar ni potreben, raw_response, normalized payload, event payload, provider error, retry diagnostics |
| Heroes | id, display/localized name, public image/reference fields | Ni posebnega private user scope-a | Sync source, maintenance in error operativa |
| Notifications | Ni public | Recipient vidi samo lastni subject/message, status in read marker | Outbox payload, channel delivery, attempts, last_error, processing diagnostics |
| Audit | Ni public | Ni običajnega user/organizer dostopa | actor IDs, previous/new row, request/operation metadata; vedno sanitizirano in auditirano |
| Analytics | Agregati iz privacy-approved public tournament lifecycle podatkov | Personal/Hero self; protected Team member; private Tournament manager | Refresh, raw source diagnostika, global operational analytics |
| Storage | Objavljene avatar/team/tournament slike na public poti | Private download po dovoljenem object read scope-u; upload intent samo za profile ownerja, team Captain-a ali tournament managerja | Signed token, service key, notranji path/metadata, orphan cleanup |
| Auth/session | Ni public | Uporabnik lahko vidi le potrebno lastno session stanje | Gesla, refresh/access tokeni, Steam session secret/JTI, service keys, IP/security podatki |

Odločitev za 1.0 je konkretna: numeric SteamID64 in OpenDota account ID nista del generičnega public Profile DTO-ja. Morebitna prihodnja opt-in javna gaming identiteta zahteva namenski sanitiziran DTO in spremembo te pogodbe; trenutni whole-row ali široki ProfileResponse ni taka odločitev.

Javni seznam iger igralca na njegovi javni strani vsebuje samo odločene igre public-eligible turnirjev (analytics contract §12, dopolnitev 6. 12. 2026). Standalone igre in igre nejavnih turnirjev se tam ne pokažejo, Steam/OpenDota account ID pa tudi tu ni javen.

Javne strani heroja, igralca in ekipe (`/stats/heroes/{slug}`, `/stats/players/{profileId}`, `/stats/teams/{slug}`, faza 4 javne analitike) štejejo samo iste javne igre. Stran obstaja samo za entiteto z javno sledjo; profil ali ekipa brez nje (na primer samo s standalone igrami ali igrami nejavnih turnirjev) in neznan ključ vrneta `404`, zato se zasebni profil ali ekipa ne razkrije. Nikoli ne pokažejo Steam/OpenDota account ID-jev ali drugih polj profila razen javnega imena. Stran ekipe ne bere `team_members` (članstvo ni javno): pokaže igralce, kot so igrali, in označi postavo zadnje igre. Stran igre nima povezave na OpenDota, ker tamkajšnje strani igre kažejo account ID-je.

Public roster nikoli ne vključuje neaktivne membership zgodovine, invitee emailov, join-request sporočil ali manual-player notes. Public registration nikoli ne vključuje contact_email, application message, metadata ali internih reviewer polj.

## 12. Public API disclosure pravila

Canonical pravilo je **minimal disclosure**.

1. Public API uporablja namenski DTO/projection z allowlisto polj; ne vrača celotne DB vrstice.
2. Public read ne uporablja SELECT * in se ne zanaša na to, da občutljiv stolpec trenutno nima vrednosti.
3. Public tournament, structure, match in analytics podatki zahtevajo hkrati **is_public = true** in lifecycle status **registration, published, live ali finished**.
4. Draft, private in archived turnir ni public samo zato, ker je flag napačno nastavljen ali ker je povezana vrstica dosegljiva.
5. Soft-deleted/disbanded ekipe in neaktivna članstva niso public.
6. Child objekt ne more biti bolj javen od parent objekta. Registration, group, match, match_game, import status in analytics podedujejo public eligibility turnirja.
7. Raw JSON, metadata, notes, contact, auth, storage path, audit in diagnostics polja niso public.
8. Public analytics sme iz private source-a objaviti samo dovoljen agregat, ki ne razkrije prepovedanega individualnega ali operativnega podatka.
9. Public response je paginiran in podvržen abuse/rate omejitvam; odsotnost prijave ni odsotnost zaščite.
10. Supabase Data API base table ni public application API pogodba. Public application API je Spring Boot endpoint z minimalnim DTO-jem.

Stanje pravil 3, 4 in 6 v bazi (6. 12. 2026, V40): RLS helper `private.can_read_tournament` in javni viewi `v_player_metrics`, `v_team_metrics`, `v_hero_metrics`, `v_tournament_metrics` in `public_match_import_status` poleg `is_public = true` zahtevajo še status registration, published, live ali finished. Draft ali archived turnir z `is_public = true` ter njegove skupine, prijave, tekme, igre in vrstice igralcev zato niso berljivi prek Supabase Data API-ja, niti za anon niti za prijavljenega uporabnika brez vloge v turnirju. Organizer, admin in kapetan prijavljene ekipe svoj nejavni turnir še vedno berejo, javni viewi pa tudi njim kažejo samo javne turnirje. Backend isto pravilo uporablja prek `PublicTournamentVisibility`; `PublicTournamentLifecycleDatabaseIntegrationTest` preveri vsak status proti bazi.

Stanje pravila 9 (6. 12. 2026): vsi `/api/public/**` endpointi gredo skozi `RequestRateLimiter`, privzeto 600 zahtev na minuto in IP naslov (`DOTAOPS_PUBLIC_API_REQUESTS_PER_MINUTE`); čez mejo je odgovor `429` s `code: RATE_LIMITED`, preden se izvede poizvedba. IP naslov določi `ClientIpAddressResolver`: `X-Forwarded-For` in `X-Real-IP` upošteva samo na zahtevi, ki pride z zaupanja vrednega proxyja (`DOTAOPS_TRUSTED_PROXIES`, privzeto samo loopback), verigo pa bere z desne, tako da vrednost, ki jo odjemalec doda sam, ne šteje. Frontend strežnik brez stalnega naslova (Vercel) obiskovalca poimenuje v `X-DotaOps-Client-IP`, ki velja samo s skupnim ključem `DOTAOPS_PROXY_KEY` (vsaj 32 znakov, samo na strežniku, nikoli v brskalniku). Samostojno gostovan Next.js strežnik obdrži `X-Forwarded-For`, ki ga pošlje obiskovalec, zato tam ključa ne nastavimo; njegove server-side zahteve se štejejo pod njegov naslov. Isti razreševalec uporabljata tudi omejitvi za Steam prijavo in importe. Obstoječi javni analytics endpointi omejijo `limit` na 100; stabilen paging in allowlista za sortiranje prideta z javnimi tabelami ([public-analytics-plan.md](../plans/public-analytics-plan.md), faza 2).

Stanje pravila 9 za nove javne endpointe (faze 2–5 javne analitike, 6. 12. 2026; pogodba v [public-analytics-api.md](public-analytics-api.md)):

- `GET /api/public/stats/heroes`, `/players` in `/teams` so paginirani (`page` od 0, `size` 1–200, privzeto 50). `sort` sprejme samo ključ iz allowliste stolpcev tabele, neznan ključ ali smer je `400`; vrstni red je stabilen (stolpec, nato ime po code pointu, nato id). Iskanje `q` ima največ 60 znakov.
- `GET /api/public/games` je paginiran (`size` 1–200, privzeto 25) in ima fiksen vrstni red brez parametra `sort`.
- Stran igre (`/api/public/games/{dotaMatchId}`) in strani heroja, igralca in ekipe (`/api/public/stats/{heroes,players,teams}/{ključ}`) vrnejo en objekt. Ključ se preveri (Dota match ID 1–20 števk, slug največ 80 znakov, profil UUID; sicer `400`). Igralci in ekipe na strani heroja ter nasprotnikovi picki in bani na strani ekipe so omejeni na deset vnosov.
- Vsi, tudi `/api/public/stats/filters`, so pod `/api/public/**` in gredo skozi isti `RequestRateLimiter`. Uspešni odgovori `PublicStatsController` in `PublicGamesController` pošljejo `Cache-Control: public, max-age=60`. Starejši `/api/public/analytics/*` endpointi te glave nimajo in ohranijo omejitev `limit` na 100.

Globalna vloga, Steam/OpenDota ID in sync timestamps niso avtomatsko javni samo zato, ker so trenutno v istem ProfileResponse. Manual-player note ni javna samo zato, ker je trenutno del public-shaped team ali tournament response-a.

## 13. Storage in external account pravila

### 13.1 Canonical Storage lifecycle

1. Browser Springu pošlje namen: object type, file name, deklarirani MIME in size.
2. Spring preveri authentication, globalno vlogo in profile/team/tournament object capability.
3. Spring določi bucket in canonical path; browser ne izbira poljubnega patha ali owner ID-ja.
4. Spring izda kratkoživ signed upload za točen objekt in dovoljene headers.
5. Browser pošlje samo byte stream na izdani Storage URL.
6. Browser pokliče Spring confirm.
7. Spring ponovno avtorizira actorja ter preveri obstoj objekta, Storage owner/path, dejanski size, content type, dovoljeno končnico in magic bytes oziroma varno re-encoding politiko.
8. Spring šele nato transakcijsko zapiše path/URL v application tabelo.
9. Neconfirmirani/orphan objekti imajo idempotenten cleanup, ki ne izbriše referenciranih objektov.

Profilni avatar upravlja owner profila. Team logo/banner upravlja samo PLAYER s Captain capabilityjem te ekipe. Tournament media upravlja samo ORGANIZER z manage capabilityjem tega turnirja. ADMIN uporablja namenski backend tok.

Public avatar/logo/banner je po uspešnem confirmu lahko read-only PUBLIC asset. Zasebni media uporablja kratkoživ signed download. Poljuben external URL, URL drugega actorja ali neposreden zapis application URL/patha je prepovedan.

Legacy multipart in Storage path RLS, ki dovoljuje write brez backend-issued intenta, nista canonical toka. **MIGRATION REQUIRED — naloga 41.**

### 13.2 External accounts

- Link, unlink, primary-account sprememba in provider sync so poslovne mutacije prek Springa.
- Spring validira provider callback/identity in strežniško določi owner profile; client-supplied profile ID ni dokaz.
- Provider account mora spoštovati uniqueness in ownership invariant.
- Owner dobi samo polja, ki jih UI potrebuje za prikaz povezave in sync statusa.
- Credential, access/refresh token, session secret, hashed state, raw provider payload in notranja napaka se nikoli ne vrnejo public ali owner DTO-ju.
- ADMIN support dostop je namenski, minimalen in auditiran.
- Neposreden frontend SELECT ali write nad profile_external_accounts in private identity helper RPC ni dovoljen.

## 14. Analytics authorization principi

To poglavje določa varnostno mejo. Ne določa podrobne source/filter/lifecycle semantike naloge 03.

- **Personal Analytics:** samo self/private profile scope.
- **Hero Mastery:** samo self/private scope, dokler ta pogodba ne uvede ločenega opt-in public player analytics produkta.
- **Protected Team Analytics:** samo aktivni član konkretne ekipe; Captain ne dobi podatkov druge ekipe. Public Team Analytics vsebuje le agregate public-eligible tekem.
- **Tournament Analytics:** public endpoint samo za public-eligible lifecycle; private endpoint samo ADMIN prek namenskega toka.
- **Organizer Analytics:** od 6. 12. 2026 samo ADMIN. ORGANIZER vodi turnirje in nima analitike (ne osebne, team, compare ne organizer pregleda); turnir upravlja na strani Organizer.
- **Compare:** samo PLAYER in ADMIN. Vsaka stran primerjave mora biti neodvisno dovoljena v istem public, self, team ali tournament kontekstu. Trenutno skupno članstvo ne sme avtomatsko odpreti private all-history drugega igralca. Od 6. decembra 2026 lahko PLAYER primerja katerakoli dva igralca, vendar le nad public turnirskimi igrami (enake številke, kot jih kažejo javne analytics strani); če deli ekipo z obema, dobi namesto tega protected scope samo nad igrami te skupne ekipe.
- **Public Analytics:** samo podatki, dovoljeni z istim tournament lifecycle in privacy contractom kot public API. is_public brez statusa ni dovolj.
- Request filter, profileId, teamId ali tournamentId lahko scope samo zoži. Nikoli ga ne sme razširiti preko actorjeve osnovne authorization odločitve.
- Raw OpenDota payload, import event payload in operativna analytics diagnostika niso public analytics.

## 15. Known gaps

Spodnje vrzeli so potrjena neskladja trenutne implementacije s canonical modelom. Niso dovoljene izjeme.

| ID | Trenutna vrzel | Posledica | Rešuje |
|---|---|---|---|
| G-01 | **RAZREŠENO:** V35 odvzame table- in column-level business DML vlogam PUBLIC, anon in authenticated; effective-grant test pokriva vseh 23 tabel | Browser z javnim ključem in lastnim JWT-jem nima osnovnega DB granta za business INSERT/UPDATE/DELETE | **RAZREŠENO — 04 / #143** |
| G-02 | **RAZREŠENO za frontend:** profile GET/POST/PATCH gre skozi Spring, neposredni SELECT/UPDATE/UPSERT in homepage read so odstranjeni | Frontend nima aktivnega business Data API table klica; preostalo DB read/privacy površino pokriva G-07 | **RAZREŠENO — 04 / #143**; DB privacy ostaja **06 / #145** |
| G-03 | **RAZREŠENO:** V36 odstrani globalni organizer/admin shortcut; manager helper zahteva exact ORGANIZER + owner/delegation ali eksplicitni ADMIN, user-private/hero/import/audit politike pa uporabljajo self, object ali admin scope | ORGANIZER samo zaradi globalne vloge ne dobi cross-user/cross-tournament DB scope-a | **RAZREŠENO — 05 / #144** |
| G-04 | **RAZREŠENO za Organizer:** organizer route-i in repository/service checki zahtevajo exact ORGANIZER + managed tournament, ADMIN pa je izrecen override. Širša enotnost admin override-ov na vseh PLAYER-only produktnih tokovih ostaja ločena | Tournament authorization uporablja zamrznjeno kombinacijo global role + capability; preostala admin-role konsolidacija ni Organizer bypass | **RAZREŠENO — 05 / #144**; preostanek **10 / #149** |
| G-05 | **RAZREŠENO:** RLS in Spring Captain capability zahtevata PLAYER, current captain ID, aktivno članstvo in nedisbandano ekipo; direct protected ownership/membership/registration state politike so fail-closed | V35 še vedno prepreči browser DML, V36 pa isto mejo izrazi tudi kot defense-in-depth | **RAZREŠENO — 05 / #144** |
| G-06 | **RAZREŠENO:** frontend globalni role tipi ne vsebujejo Captain, metadata fallback je vedno PLAYER, backend implicitni provisioning pa iz metadata ne dodeli vloge | Client metadata ne odpre privileged UI ali application authority | **RAZREŠENO — 05 / #144** |
| G-07 | **RAZREŠENO (V50):** anon bere le javne stolpce profiles, teams, team_manual_players, tournament_registration_members, tournament_groups in match_imports; javni seznam ekip turnirja ne vrača več opombe manual playerja; nekdanji člani aktivnih ekip so javni (dopolnilo 6. 12.), razpuščene ekipe ostanejo skrite | Minimal disclosure za anon je uveljavljen v bazi in testiran | **RAZREŠENO — 06 / #145**; projekcije za authenticated ostanejo za **10 / #149** |
| G-08 | **RAZREŠENO:** backend javne analytics poizvedbe uporabljajo `PublicTournamentVisibility` (#171), V40 pa isti pogoj statusa doda v `private.can_read_tournament` in javne `v_*` viewe | Draft ali archived turnir z `is_public = true` ne uhaja več prek Data API ali analytics poti | **RAZREŠENO — 06 / #145** (baza) in **32 / #171** (backend) |
| G-09 | **RAZREŠENO (V50):** EXECUTE na private funkcijah in public trigger funkcijah je odvzet PUBLIC, anon in authenticated; nazaj so dodeljeni le RLS helperji, authenticated nima več USAGE na private, nove funkcije privzeto niso izvršljive za PUBLIC | `refresh_dotaops_analytics` in `write_audit_log` nista izvršljiva brskalniškim vlogam | **RAZREŠENO — 06 / #145** |
| G-10 | Import status/events lahko bere vsak authenticated; create/retry ni zanesljivo vezan na requesterja ali managed match/tournament | IDOR in cross-organizer import scope | **07 / #146** |
| G-11 | Compare dovoljuje protected podatke za trenutna teammate-a brez omejitve na konkretni team/tournament context | Private all-history drugega playerja se lahko razkrije zaradi samega članstva | **07 / #146** |
| G-12 | Steam cookie ima production-nevarne defaulte/fallback secret, ni server-side revocation; frontend logout ne pokliče tudi Steam logouta; CSRF je izklopljen | Seja lahko ostane veljavna, cookie mutacije in production konfiguracija niso fail-closed | **08 / #147** |
| G-13 | Proxy IP headerjem se zaupa brez trusted-proxy meje, limiter pa je in-memory/per-instance | Spoofing ali več instanc lahko obide abuse omejitve | **08 / #147** |
| G-14 | Legacy multipart in public bucket tokovi sobivajo s signed tokom; Storage RLS dovoljuje direct path write; confirm ne preveri dejanskega objekta/MIME/magic bytes; ni celovitega cleanup-a | Lažen DB link, spoofan ali orphan objekt ter bypass backend-issued intenta | **41 / #180 — MIGRATION REQUIRED** |
| G-15 | post_flyway_hardening.sql še vedno utrdi samo flyway_schema_history in se izvaja ročno; application DML grante verzionirano zapre V35, Organizer/Captain object scope pa V36 | Sistematični private-schema/function ACL-i namenoma ostajajo ločeni | **06 / #145** |

## 16. Follow-up roadmap tasks

Ta dokument ne pušča odprte vloge, privacy razreda ali trust-boundary vprašanja, ki bi blokiralo naloge 03–17. Nadaljnje naloge implementirajo zamrznjeno pogodbo:

| Roadmap | Odgovornost po tej pogodbi |
|---|---|
| **03 / #142 — Zamrzni analytics source in scope pogodbo** | Določi source/filter/lifecycle podrobnosti znotraj authorization meja poglavja 14 |
| **04 / #143 — Zapri neposredne Supabase poslovne write poti** | Odvzame client DML, odstrani frontend write fallbacke in vzpostavi backend-only mutations |
| **05 / #144 — Utrdi Organizer in Captain RLS pravila** | **IMPLEMENTIRANO:** V36 in Spring authorization uveljavita ORGANIZER + tournament capability ter PLAYER + active-team Captain capability brez cross-object pravic |
| **06 / #145 — Utrdi public privacy in DB funkcijske grante** | Minimalni public DTO/viewi, lifecycle filtri, skrita občutljiva polja in least-privilege private function ACL |
| **07 / #146 — Utrdi import in analytics object scope** | Requester/manager import scope, varni retry/events in Compare brez teammate all-history |
| **08 / #147 — Utrdi Steam session, logout, CSRF in rate limiting** | Fail-closed cookie/session lifecycle, enoten logout, CSRF/origin, trusted proxy in distributed limiter |
| **10 / #149 — Dodaj security regression teste** | Pozitivni in negativni testi za frozen role/capability/privacy pogodbo |
| **15 / #154 — Konsolidiraj canonical tournament in match API pogodbo** | Konkretni endpoint/state prehodi, vključno z registration cancellation, brez razširitve tukaj določenega scope-a |
| **41 / #180 — Konsolidiraj in utrdi storage upload pipeline** | En signed upload/confirm/download lifecycle, content verification in orphan cleanup |

Nobena follow-up naloga ne sme ponovno uvesti CAPTAIN kot globalne vloge, dodati REFEREE/ANALYST v DotaOps 1.0, spremeniti RLS v nadomestilo za Spring authorization ali razširiti neposredni Supabase allowlist brez izrecne spremembe tega canonical dokumenta.

## 17. Ranljivosti odvisnosti (#148)

- `frontend-ci.yml` po `npm ci` zažene `npm audit --omit=dev --audit-level=high`. Produkcijska odvisnost z ranljivostjo stopnje high ali critical ustavi CI.
- Popravek ima prednost pred izjemo: najprej nadgradnja neposredne odvisnosti (npr. `next`, ki potegne `postcss`, `sharp` in druge), nato ciljna nadgradnja tranzitivne. Splošnih `overrides` ne uporabljamo.
- Izjema je dovoljena le, če popravka še ni ali ranljiva pot v DotaOps ni dosegljiva. Vpiše se v spodnjo tabelo in v `.github/` ne utiša celotnega audita.

| CVE / GHSA | Paket | Vpliv na DotaOps | Omilitev | Lastnik | Velja do |
|---|---|---|---|---|---|
| – | – | Trenutno ni izjem (7. 12. 2026: `npm audit --omit=dev` brez ranljivosti po nadgradnji na `next` 16.5.1). | – | – | – |

Backend skeniranje odvisnosti in SBOM (CycloneDX) za obe aplikaciji še nista vključena; čakata na izbiro orodja (glej `docs/plans/open-issues-plan.md`, Decisions for you).

## 18. Steam seja, odjava, izvor zahtev in omejevanje (#147)

- **Skrivnost seje.** `STEAM_SESSION_JWT_SECRET` nima več nadomestka v `SUPABASE_JWT_SECRET`. Ko Steam vrača na `https` naslov (produkcija), se backend ne zažene brez lastne skrivnosti (vsaj 32 bajtov, različna od Supabase skrivnosti) in brez `STEAM_SESSION_COOKIE_SECURE=true` (`SteamSessionSettingsCheck`). Lokalno, prek `http`, manjkajoča skrivnost le izklopi Steam prijavo z opozorilom.
- **Piškotek.** Vedno `HttpOnly`, v produkciji `Secure`, `SameSite=Lax`. Lax je izbran, ker se brskalnik po Steam OpenID vrne na stran z navigacijo z drugega izvora (GET) in mora piškotek poslati; `Strict` bi uporabnika po prijavi prikazal kot neprijavljenega. Pred ponarejenimi pisanji ščiti preverjanje izvora spodaj, ne SameSite.
- **Odjava.** `POST /api/auth/steam/logout` zapiše `jti` piškotka v `private.steam_session_revocations` (V49) do izteka piškotka, nato piškotek izbriše z istimi atributi. Filter ob vsaki zahtevi s piškotkom preveri preklic, zato kopija piškotka po potrjenem preklicu dobi 401. Next.js pot `/api/steam/logout` izbriše lokalna Steam piškotka tudi, kadar backend ne potrdi preklica. V tem primeru odgovori s HTTP `503` in kodo `STEAM_LOGOUT_UNCONFIRMED`, prijavni zaslon pa uporabniku pojasni stanje.
- **Izvor zahtev (CSRF).** Pisanje (ne GET/HEAD/OPTIONS), ki ga overi Steam piškotek, mora imeti `Origin` s seznama `CORS_ALLOWED_ORIGIN_PATTERNS`; če brskalnik `Origin` izpusti, šteje izvor iz `Referer`. `Origin: null` in tuji izvori dobijo 403. Zahteve z `Authorization: Bearer` tega preverjanja ne potrebujejo, ker jih brskalnik ne pošlje sam. Next.js Steam proxy že sam zavrne pisanja z drugega izvora in posreduje `Origin` backendu.
- **Omejevanje.** Števci `RequestRateLimiter` so v `private.rate_limit_counters` (en upsert na ključ in okno), ključ je obseg in uporabnik ali IP naslov. Vse instance backenda si delijo štetje; odgovor je povsod 429 `RATE_LIMITED`. IP naslov določi `ClientIpAddressResolver`: `X-Forwarded-For` šteje le od zaupanja vrednega proxyja. Števec se prišteje v transakciji klicatelja, zato zahteva, ki kasneje pade, svoj prispevek vrne; omejitve se preverijo pred drugim delom.

## 19. Pravice brskalniških vlog v bazi (#145)

Frontend Supabase uporablja le za prijavo in storage; vse strani berejo prek Springa, ki se poveže kot lastnik migracij. Spodnje pravice zato veljajo za vsakogar, ki ima javni anon ključ in kliče PostgREST neposredno. V50 jih nastavi, `DatabasePolicyIntegrationTest` pa ob vsakem buildu preveri, da se seznam ni spremenil.

- **Funkcije.** Nobena funkcija v `private` ni izvršljiva za PUBLIC. RLS politike kličejo helperje kot vloga, ki poizveduje, zato ta potrebuje EXECUTE (ne USAGE na shemi, ker politika hrani funkcijo, ne imena):
  - `anon` in `authenticated`: `can_read_tournament`, `can_read_match`, `can_read_match_game`, `can_read_registration`, `can_manage_tournament`, `is_team_captain`, `is_active_team_member`, `current_profile_id`;
  - samo `authenticated`: `can_officiate_tournament`, `can_officiate_match`, `can_officiate_match_game`, `is_admin`, `is_organizer`, `storage_profile_avatar_owner`, `storage_team_asset_owner`.
  Vsi so SECURITY DEFINER s fiksnim `search_path` in odgovorijo le da ali ne o klicatelju.
- **Shema `private`.** Brskalniške vloge nimajo USAGE, zato funkcije ne morejo poklicati po imenu.
- **Nove funkcije** po V50 privzeto niso izvršljive za PUBLIC, `anon` ali `authenticated`. Migracija, ki želi funkcijo ponuditi brskalniku, jo dodeli izrecno in jo doda v test.
- **Tabele.** Brskalniške vloge nimajo TRUNCATE (ta obide RLS), REFERENCES ali TRIGGER; INSERT, UPDATE in DELETE je odvzel že V35. `anon` bere le javne stolpce: brez povezave na auth uporabnika, platformne vloge in časov sinhronizacije profila, ustvarjalca ekipe, opombe kapetana o manual playerju, nastavitev skupine, naročnika in napake uvoza. Nima dostopa do `notification_outbox`, `profile_external_accounts`, `team_join_requests`, `team_invitations`, `match_import_events` in `audit_log`.
- **Članstva.** Nekdanji člani aktivne ekipe so javni (dopolnilo javne pogodbe 6. 12. 2026). Vrstice razpuščenih ekip ostanejo skrite.

## 20. Varnostna matrika in regresijski testi (#149)

Vsaka vrstica ima dovoljen in zavrnjen primer; zadnji stolpec pove, kateri test jo drži. `✓` pomeni dovoljeno, `✗` zavrnjeno (401 brez prijave, 403 s prijavo, 42501 v bazi), `lastno` pomeni dovoljeno le na lastnem objektu. Captain ni vloga, ampak zmožnost aktivnega člana na lastni ekipi; organizer je zmožnost na lastnih ali delegiranih turnirjih.

### 20.1 API (Spring)

| Vir | Neprijavljen | Player | Captain | Organizer | Admin | Test |
|---|---|---|---|---|---|---|
| Javni turnirji, ekipe, statistika, igre | ✓ | ✓ | ✓ | ✓ | ✓ | `SecurityMatrixApiIntegrationTest`, `PublicTournamentOverviewIntegrationTest`, `PublicGamesIntegrationTest` |
| Lasten profil, obvestila, nadzorna plošča | ✗ | lastno | lastno | lastno | lastno | `SecurityMatrixApiIntegrationTest` |
| Polja profila (vloga, Steam, OpenDota) | ✗ | ✗ | ✗ | ✗ | ✗ | `SecurityMatrixApiIntegrationTest.aProfileUpdateCannotRaiseTheRoleOrSetTheSteamId` |
| Urejanje ekipe, vabila, člani | ✗ | ✗ | lastno | ✗ | ✓ | `SecurityMatrixApiIntegrationTest`, `TeamRosterApiIntegrationTest` |
| Upravljanje turnirja, prijave, osebje | ✗ | ✗ | ✗ | lastno | ✓ | `SecurityMatrixApiIntegrationTest`, `RegistrationReviewConcurrencyIntegrationTest` |
| Tekme: urnik, začetek, rezultat | ✗ | ✗ | ✗ | lastno | ✓ | `SecurityMatrixApiIntegrationTest`, `MatchActionConcurrencyIntegrationTest` |
| Povezovanje iger s tekmo | ✗ | ✗ | ✗ | lastno | ✓ | `LinkedMatchImportIntegrationTest.onlyManagersOfTheTournamentCanLinkGames` |
| Uvoz lastnih iger | ✗ | lastno | lastno | lastno | lastno | `OwnMatchImportIntegrationTest` |
| Branje importa tekme in njegovih dogodkov (tuj import vrne 404, ne 403) | ✗ | zahtevatelj ali igralec v igri | zahtevatelj | upravljavec turnirja tekme | ✓ | `SecurityMatrixApiIntegrationTest`, `MatchImportRepositoryIntegrationTest.canRead…` |
| Ponovni poskus importa | ✗ | ✗ | ✗ | lastno (tuj turnir vrne 404) | ✓ | `SecurityMatrixApiIntegrationTest`, `LinkedMatchImportIntegrationTest.managerCanRetryAFailedLinkedImport` |
| Osebna analitika | ✗ | lastno | lastno | lastno | lastno | `PersonalAnalyticsIntegrationTest` |
| Analitika ekipe in primerjava | ✗ | član ekipe | član ekipe | član ekipe | ✓ | `AnalyticsComparisonIntegrationTest`, `TeamAnalyticsIntegrationTest` |
| Revizijski dnevnik, osvežitev analitike | ✗ | ✗ | ✗ | ✗ | ✓ | `SecurityMatrixApiIntegrationTest` |
| Steam seja: odjava prekliče piškotek, tuj izvor, ponarejen `X-Forwarded-For`, skupno štetje | – | ✓ / ✗ | ✓ / ✗ | ✓ / ✗ | ✓ / ✗ | `SteamSessionSecurityIntegrationTest` |

### 20.2 Baza (Supabase vloge `anon` in `authenticated`)

| Vir | anon | authenticated | Test |
|---|---|---|---|
| INSERT, UPDATE, DELETE na katerikoli tabeli v `public` in `private` | ✗ | ✗ | `SecurityMatrixDatabaseIntegrationTest.browserRolesCannotWriteAnyTable` |
| RLS vklopljen na vsaki tabeli v `public` | – | – | `SecurityMatrixDatabaseIntegrationTest.everyPublicTableHasRowLevelSecurity` |
| Tabele v `private` | ✗ | ✗ | `SecurityMatrixDatabaseIntegrationTest.browserRolesCannotReadPrivateTables` |
| Javni stolpci profilov, ekip, turnirjev, tekem | ✓ | ✓ | `DatabasePolicyIntegrationTest.anonReadsOnlyTheDocumentedTablesAndColumns`, `SecurityMatrixDatabaseIntegrationTest.signedInUsersDoNotReadPrivateColumns` |
| Zasebni stolpci (povezava na auth, vloga, opombe, kontakt, nastavitve) | ✗ | ✗ | isto |
| Obvestila, zunanji računi, vabila | ✗ | lastno | `SecurityMatrixDatabaseIntegrationTest.aPlayerReadsOnlyTheirOwnPrivateRows` |
| Osnutki in zasebni turnirji | ✗ | organizator, admin, prijavljeni kapetan | `PublicTournamentLifecycleDatabaseIntegrationTest`, `RoleCapabilityPolicyIntegrationTest` |
| Revizijski dnevnik | ✗ | admin | `DatabasePolicyIntegrationTest.onlyAdminCanReadAuditLogThroughAuthenticatedRole` |
| Objekti v Storage (`storage.objects`): nalaganje, seznam, brisanje | ✗ | ✗ (tudi v lastni mapi avatarja) | `MigrationIntegrationTest.storageBucketsArePublicAndBrowsersCannotUploadListOrDeleteObjects` |
| Viewi in materializirani viewi | ✗ | ✗ | `DatabasePolicyIntegrationTest.browserRolesHaveNoPrivilegesOnViews` |
| Funkcije v `private` | le RLS helperji (§19) | le RLS helperji (§19) | `DatabasePolicyIntegrationTest.browserRolesExecuteOnlyTheDocumentedPolicyHelpers`, `browserRolesCannotCallPrivateFunctions` |
| SECURITY DEFINER brez `search_path`, nova funkcija z EXECUTE za PUBLIC | ✗ | ✗ | `DatabasePolicyIntegrationTest` |

Vsi testi tečejo v `backend-ci.yml` (korak »Run Postgres integration tests«) na sveže migrirani bazi Postgres 16 brez produkcijskih podatkov. CI pred tem postavi minimalen Supabase Storage, zato storage del migracij in test zgornje vrstice o Storage tečeta tudi v CI. Korak za njim podre CI, če je bil kakšen test preskočen ali kakšen integracijski razred sploh ni tekel ([backend-reliability-tests.md](../evidence/backend-reliability-tests.md)). Ponovno odprta neposredna mutacija, nov grant ali izgubljeno preverjanje lastništva podre CI. Da je ta CI obvezen pogoj za merge v `development` in `main`, je nastavitev zaščite vej na GitHubu.

## 21. Observability: poročila o napakah, metrike in logi (#184)

Podrobnosti so v [observability.md](observability.md).

- **`POST /api/client-errors`** je javen, ker se napake zgodijo tudi na javnih straneh. Sprejme le fiksno obliko: `kind` je `error` ali `unhandledrejection`, besedila imajo omejeno dolžino, `release` vsebuje le črke, številke, `.`, `_` in `-`. Na IP naslov sprejme največ 30 poročil v 10 minutah, nato vrne 429 `RATE_LIMITED`. Besedila ponovno očisti, jih zapiše v log in prešteje; nič ne shrani v bazo in nič ne pošlje tretjim.
- **`/actuator/prometheus`** ima svojo verigo filtrov in zahteva `Authorization: Bearer` z vrednostjo `DOTAOPS_METRICS_SCRAPE_TOKEN` (primerjava v konstantnem času). Brez nastavljene spremenljivke je zaprt (401); JWT uporabnika tu ne velja. Drugi actuator endpointi (`env`, `metrics`, `beans` ...) niso izpostavljeni, `health` pa anonimnemu klicatelju pokaže le status brez komponent.
- **Logi** v JSON obliki gredo skozi `LogRedaction`: žetoni, piškotki, ključi ponudnikov, gesla, JWT in e-poštni naslovi se zamenjajo z `[REDACTED]`. Telesa zahtev in odgovori ponudnikov se ne logirajo; redakcija je varovalka, ne pravilo.
- **Oznake metrik** vsebujejo predloge poti (`/api/teams/{teamId}`, `/channels/{channelId}/messages`), nikoli id-jev uporabnikov ali kanalov, žetonov ali IP naslovov.
- **Testi:** `ObservabilityEndpointsTest`, `MetricsScrapeAuthorizationTest`, `LogRedactionTest`, `StructuredLogRedactionTest`, `ClientErrorRecorderTest`, `DiscordNotificationDeliveryProviderTest.theClientMetricsNameTheRouteButNoUserChannelOrToken`.
