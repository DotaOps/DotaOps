-- A tournament photo: the public URL of an image the organizer uploads through the backend
-- (POST /api/organizer/tournaments/{id}/image), stored in the public images bucket under tournaments/{id}/image/.
-- Shown on the tournament list and on the tournament page. Null means no photo; the app then shows its plain header.
-- Readable like the other tournament columns (same row policies); only the backend writes it.

alter table public.tournaments
  add column if not exists image_url text;

alter table public.tournaments
  drop constraint if exists tournaments_image_url_format;
alter table public.tournaments
  add constraint tournaments_image_url_format
  check (image_url is null or (char_length(image_url) between 1 and 1024 and image_url ~ '^https?://'));

comment on column public.tournaments.image_url is
  'Public URL of the tournament photo in Supabase Storage (tournaments/{id}/image/), or null for none.';
