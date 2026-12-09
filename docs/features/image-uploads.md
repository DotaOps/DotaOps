# Image uploads

How avatars, team logos and team banners get into storage.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- The file goes from the browser straight to Supabase Storage. It never passes through the backend.
- The backend hands out a signed upload address, and checks the file afterwards.
- Files that nothing uses are deleted by a background job.

## The flow

```mermaid
sequenceDiagram
  participant B as Browser
  participant A as Backend
  participant S as Supabase Storage
  B->>A: ask for an upload URL
  A-->>B: signed URL and path
  B->>S: PUT the file
  B->>A: confirm the path
  A->>S: read size, type and first bytes
  A-->>B: saved, or rejected
```

## Kinds

| Kind | Largest size | Who may upload |
| --- | --- | --- |
| Avatar | 2 MB | The profile's owner |
| Team logo | 2 MB | The team's captain, or an admin |
| Team banner | 5 MB | The team's captain, or an admin |

Allowed formats: PNG, JPEG and WebP.

## What the confirm step checks

- The path belongs to the caller, or to the caller's team, and is of the right kind.
- The object exists and is not older than 6 hours.
- The size is within the limit.
- The content type matches the file extension.
- The first bytes are the signature of that format. A renamed file is refused.

A rejected file is deleted at once.

## Cleanup

`StorageCleanupJob` runs every hour. It deletes an object when it is older than 24 hours **and** no profile or
team refers to it. This removes abandoned uploads and images that a newer one replaced.

## The tournament image is different

`POST /api/organizer/tournaments/{id}/image` takes the file as a multipart request through the backend, up to
5 MB. It is not part of the signed-upload flow.

## Needs

Uploads need `SUPABASE_SERVICE_ROLE_KEY` on the backend. Without it, the rest of the application works and uploads
are refused. The key never reaches the frontend.

## Where to look

| What | Where |
| --- | --- |
| Code | `storage/service/StorageUploadService.java`, `ImageKind.java`, `ImageFormat.java`, `StorageCleanupService.java` |
| Endpoints | `/api/me/avatar/upload-url`, `/api/me/avatar/confirm`, `/api/teams/{id}/logo/...`, `/api/teams/{id}/banner/...` |
| Frontend | `frontend/src/lib/signed-upload.ts`, `signed-upload-client.ts` |
| Full contract | [backend-storage-upload-api.md](../reference/backend-storage-upload-api.md) (in Slovenian) |
| Tests | `StorageUploadServiceTest`, `StorageCleanupIntegrationTest` |

Related decision: [Images upload directly to storage](../decisions/0014-direct-image-uploads.md).
