# Backend Storage Upload API

## Namen

En upload pipeline za javne slike uporabnikov (BE/DB-26, utrjen v 41. Konsolidiraj in utrdi storage upload pipeline,
#180, 8. 12. 2026):

- avatarji profilov,
- logotipi ekip,
- bannerji ekip.

Vse tri slike imajo isti zivljenjski cikel:

1. **Upload URL.** Backend preveri, kdo nalaga, ter ime, tip in velikost datoteke, nato pri Supabase Storage s service
   kljucem ustvari signed upload URL za **novo, unikatno pot**.
2. **Upload.** Brskalnik datoteko poslje naravnost v Storage z `PUT` na ta URL.
3. **Confirm.** Backend prebere shranjeni objekt in ga preveri (spodaj). Sele ko preverjanje uspe, zapise pot in javni
   URL v `profiles` oziroma `teams`. Objekt, ki preverjanje ne prestane, backend izbrise.
4. **Pospravljanje.** `StorageCleanupJob` brise objekte, ki jih nobena vrstica ne uporablja: zavrnjene ali opuscene
   uploade in slike, ki jih je zamenjala novejsa.

Stari multipart endpointi (`POST /api/me/avatar`, `POST /api/teams/{teamId}/logo`, `POST /api/teams/{teamId}/banner`)
so odstranjeni; frontend jih ne uporablja vec.

## Vrste slik

Vse vrste so opisane na enem mestu, v `storage/service/ImageKind.java` (bucket, mapa, ime, najvecja velikost) in
`ImageFormat.java` (MIME tip, koncnica, zacetni bajti).

| Vrsta | Bucket | Pot | Najvec | Tipi |
| --- | --- | --- | --- | --- |
| Avatar | `avatars` | `profiles/{profileId}/avatar-{uuid}.{png\|jpg\|webp}` | 2 MB | PNG, JPEG, WebP |
| Logo ekipe | `team-assets` | `teams/{teamId}/logo-{uuid}.{png\|jpg\|webp}` | 2 MB | PNG, JPEG, WebP |
| Banner ekipe | `team-assets` | `teams/{teamId}/banner-{uuid}.{png\|jpg\|webp}` | 5 MB | PNG, JPEG, WebP |

- Vsak upload dobi svoj `{uuid}`, zato nov upload nikoli ne prepise objekta, ki ga vrstica ze uporablja, in CDN ne
  vraca stare slike. Signed URL je ustvarjen brez `x-upsert`: drugi upload na isto pot Storage zavrne.
- `fileName` iz zahteve se uporabi samo za preverjanje koncnice; ime nikoli ni del poti.
- SVG, GIF in druge vrste niso dovoljene.
- Poti s fiksnim imenom izpred #180 (`avatar.png`, `logo.webp`, ...) ostanejo veljavne za vrstice, ki jih ze imajo.
  Check constrainti v bazi (`V55`) dovolijo obe obliki in nic drugega.

## Pravice

| Vrsta | Kdo |
| --- | --- |
| Avatar | prijavljeni uporabnik, samo za svoj profil |
| Logo, banner | aktivni kapetan ekipe (`teams.captain_profile_id` in aktivno clanstvo) ali admin |

Pravilo za ekipe je isto kot za ostale spremembe ekipe v `TeamService`.

## Preverjanje ob confirmu

`StorageUploadService.verifyUpload`, za vse tri vrste enako:

| Preverjanje | Ce ne uspe |
| --- | --- |
| Bucket je bucket te vrste | 400 `Storage bucket is invalid.` |
| Pot pripada klicatelju oziroma njegovi ekipi in je prave vrste (logo ni banner) | 403, objekt se ne bere |
| `publicUrl`, ce je podan, je backendov javni URL za to pot | 400 |
| Objekt obstaja (`GET /storage/v1/object/info/...`) | 400 `... upload was not found.` |
| Objekt ni starejsi od 6 ur (signed URL velja 2 uri) | 400 `... upload has expired.`, objekt izbrisan |
| Velikost je vec kot 0 in najvec omejitev vrste | 400, objekt izbrisan |
| Content type, ki ga je zapisal Storage, je tip, ki ga doloca koncnica poti | 400, objekt izbrisan |
| Prvi bajti (Range `bytes=0-11`) so podpis tega formata: PNG `89 50 4E 47 0D 0A 1A 0A`, JPEG `FF D8 FF`, WebP `RIFF....WEBP` | 400 `... is not a valid png image.`, objekt izbrisan |

Ce je pot ze trenutna pot vrstice, confirm ne spremeni nicesar v Storage (ponovljen confirm je varen). Ce brisanje
zavrnjenega objekta ne uspe, je odgovor se vedno 400; objekt pobere pospravljanje.

Bucketa imata tudi svoje omejitve (`file_size_limit`, `allowed_mime_types` iz V32): prevelik upload Storage zavrne ze
pri `PUT`.

## Pospravljanje

`StorageCleanupService` (zaganja ga `StorageCleanupJob`):

- bere `storage.objects` v bucketih `avatars` (samo pod `profiles/`) in `team-assets` (samo pod `teams/`);
- izbrise objekt, ce je starejsi od `grace` **in** ga nobena vrstica ne uporablja: ne `profiles.avatar_path`,
  `teams.logo_path` ali `teams.banner_path`, ne javni URL v `avatar_url`, `logo_url` ali `banner_url`. Tudi razpuscene
  ekipe stejejo;
- brise prek Storage API (`DELETE /storage/v1/object/{bucket}`), ki pobrise tudi datoteko; manjkajoce poti ignorira,
  zato je ponoven zagon varen;
- brez Storage nastavitev ali brez sheme `storage` (npr. CI) ne naredi nicesar.

`grace` mora biti daljsi od 6-urnega okna za confirm, sicer se backend ne zazene. Tako pospravljanje ne more izbrisati
objekta, ki ga uporabnik se lahko potrdi.

| Nastavitev | Privzeto |
| --- | --- |
| `dotaops.storage.cleanup.enabled` (`DOTAOPS_STORAGE_CLEANUP_ENABLED`) | `true` |
| `dotaops.storage.cleanup.interval` | `1h` |
| `dotaops.storage.cleanup.grace` | `24h` |
| `dotaops.storage.cleanup.batch-size` | `200` na bucket in zagon |

## Storage politike (V55)

Brskalnik v ta bucketa ne pise vec s svojo sejo, zato `storage.objects` nima nobene `dotaops` politike vec:

- signed upload URL deluje brez politike (preverjeno na lokalnem Supabase Storage);
- backend bere in brise s service kljucem;
- javni URL-ji (`/storage/v1/object/public/...`) delujejo, ker sta bucketa javna;
- prijavljen uporabnik ne more vec prepisati ze preverjene slike z drugimi bajti (prej je to dovolila update politika),
  anonimni ali prijavljeni klic pa ne more nalagati ali nasteti tujih objektov.

Funkciji `private.storage_profile_avatar_owner` in `private.storage_team_asset_owner` sta odstranjeni, ker sta sluzili
samo tem politikam.

## API

### Upload URL

```http
POST /api/me/avatar/upload-url
POST /api/teams/{teamId}/logo/upload-url
POST /api/teams/{teamId}/banner/upload-url
Content-Type: application/json
```

```json
{ "fileName": "avatar.png", "contentType": "image/png", "fileSizeBytes": 123456 }
```

Odgovor:

```json
{
  "data": {
    "bucket": "avatars",
    "path": "profiles/PROFILE_ID/avatar-UPLOAD_UUID.png",
    "uploadUrl": "https://PROJECT.supabase.co/storage/v1/object/upload/sign/avatars/profiles/PROFILE_ID/avatar-UPLOAD_UUID.png?token=...",
    "uploadToken": "...",
    "uploadMethod": "PUT",
    "requiredHeaders": { "cache-control": "max-age=3600", "content-type": "image/png" },
    "publicUrl": "https://PROJECT.supabase.co/storage/v1/object/public/avatars/profiles/PROFILE_ID/avatar-UPLOAD_UUID.png",
    "expiresInSeconds": 7200,
    "maxFileSizeBytes": 2097152,
    "contentType": "image/png",
    "upsert": false
  }
}
```

### Upload

`PUT` na `uploadUrl` z `requiredHeaders` in datoteko kot telesom. Avtorizacija ni potrebna: URL vsebuje token.

### Confirm

```http
POST /api/me/avatar/confirm
POST /api/teams/{teamId}/logo/confirm
POST /api/teams/{teamId}/banner/confirm
Content-Type: application/json
```

```json
{ "bucket": "avatars", "path": "profiles/PROFILE_ID/avatar-UPLOAD_UUID.png", "publicUrl": "..." }
```

Avatar vrne `{ avatarUrl, message, persisted }`, logo in banner vrneta ekipo. Confirm zapise `*_url`, `*_path` in
`updated_at`.

### Odstranitev

`DELETE /api/teams/{teamId}/logo` in `/banner` nastavita URL in pot na `null`; objekt nato pobere pospravljanje.

### Frontend

`frontend/src/lib/signed-upload.ts` (`uploadImageWithSignedUrl`) naredi vse tri korake za vse tri vrste; uporabljajo ga
`uploadCurrentUserAvatar` (`lib/auth.ts`) ter `uploadTeamLogo` in `uploadTeamBanner` (`lib/team-data.ts`). Nastavitve
ekipe imajo upload in odstranitev bannerja.

## Fotografija turnirja (V43)

```http
POST   /api/organizer/tournaments/{tournamentId}/image   (multipart, polje "image")
DELETE /api/organizer/tournaments/{tournamentId}/image
```

Ni del tega pipelina (organizer funkcija, izpuscena v #180). Dostop: kdor lahko upravlja turnir (admin ali organizer
oziroma staff turnirja); arhiviranega turnirja ni mogoce spreminjati. Uporablja multipart pot v `dotaops-images`:
`tournaments/{tournamentId}/image/{uuid}.{png|jpg|webp}`, najvec 5 MB. Upload posodobi `tournaments.image_url` in
`tournaments.updated_at`; `DELETE` nastavi `image_url` na `null`, datoteka ostane v bucketu.

## Varnostna pravila

- Backend ne vraca Supabase `service_role` kljuca.
- `uploadToken` je vezan na bucket in pot in velja 7200 sekund.
- Backend sam doloci pot iz profila oziroma ekipe in nakljucnega UUID-ja.
- Vrstica dobi pot sele po preverjanju na strezniku; tujega URL-ja ali tuje poti ni mogoce potrditi.
- Captain je pravilo na ravni ekipe (`teams.captain_profile_id`); globalne `TEAM_CAPTAIN` role ni.

## Audit

`public.profiles` in `public.teams` sta v audit projekciji; vidna so samo varna polja, med njimi `avatar_url`,
`avatar_path`, `logo_url`, `logo_path`, `banner_url` in `banner_path`. Confirm pise v transakciji, zato audit dobi
igralca zahteve.

## Testi

- `StorageUploadServiceTest`: upload URL-ji, pravice in vsi zavrnjeni confirmi (manjkajoc, tuj, prevelik, prazen,
  napacen tip, ponarejeni bajti, potekel) ter brisanje zavrnjenega objekta.
- `SupabaseImageStorageServiceTest`: klici Storage API (sign brez upserta, info, Range, delete).
- `StorageUploadControllerTest`, `SecurityConfigTest`.
- `StorageCleanupIntegrationTest`: pospravljanje na Postgresu z minimalno `storage.objects`; brise samo stare objekte,
  ki jih nihce ne uporablja, ponovni zagon ne najde nicesar.
- `MigrationIntegrationTest`: bucketa sta javna in nimata `dotaops` politik (ce shema `storage` obstaja).
- `DatabasePolicyIntegrationTest`: check constrainti poti in odstranjeni funkciji.
- `frontend/src/lib/signed-upload.test.ts`: zaporedje upload URL, `PUT`, confirm; brez confirma ob neuspelem uploadu.

8. 12. 2026 je bil celoten tok preverjen tudi na lokalnem Supabase Storage (enkratni test, ni v repozitoriju): pravi
PNG je bil sprejet, HTML s koncnico `.png` in PNG s tipom `image/jpeg` zavrnjena in izbrisana, neobstojec objekt
zavrnjen, ponoven `PUT` na isto pot zavrnjen (400), 3 MB datoteka zavrnjena ze pri `PUT`. V javnem bucketu brez
politike je javni URL vrnil 200, anonimno nastevanje prazen seznam in anonimni upload 400.
