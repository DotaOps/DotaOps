# 14. Images upload directly to storage and are checked afterwards

> **Status:** accepted · **In force since:** migration V55 · **Recorded:** 9 December 2026

## Context

Users upload avatars, team logos and team banners. A file from a browser cannot be trusted: its name and its
declared type can say anything. The backend runs on a small instance, and the storage service can take uploads by
itself.

## Decision

1. The backend creates a **signed upload address** for one path, with its service key.
2. The browser sends the file straight to storage.
3. The browser asks the backend to **confirm**. The backend reads the object's size, type and first bytes.
4. Only a confirmed object is referenced by a profile or team. A rejected one is deleted.

Every upload gets its own path, so an upload never replaces an image that is in use.

## Alternatives

| Option | Why not |
| --- | --- |
| Send the file through the backend | File bytes would pass through the smallest part of the system |
| Let the browser write to storage under row policies | A policy can check the path, but not what is in the file |
| Trust the declared content type | A renamed file would pass |

## Consequences

- An upload has three steps instead of one. The frontend must handle a failure at each.
- Abandoned and replaced files stay in storage until the cleanup job deletes them.
- Uploads need the service key on the backend. Without it they are refused, and the rest of the application
  works.
- The tournament image still goes through the backend as a multipart request. It predates this decision.

## Evidence

| What | Where |
| --- | --- |
| Description | [Image uploads](../features/image-uploads.md), [backend-storage-upload-api.md](../reference/backend-storage-upload-api.md) |
| Code | `storage/service/StorageUploadService.java`, `StorageCleanupService.java` |
| Tests | `StorageUploadServiceTest`, `StorageCleanupIntegrationTest` |
