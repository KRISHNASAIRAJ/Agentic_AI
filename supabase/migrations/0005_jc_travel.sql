-- Travel map history (Google Timeline imports + live Jupiter Connect routes).
-- Run in the Supabase SQL Editor for project rkmouoglorsnijmemmcd:
--   supabase db push   (or paste this file into the SQL editor)
-- Every row is scoped to its owner by RLS. Normalized polylines keep the cloud
-- copy small; the original Timeline JSON is archived gzipped in private Storage.

create table if not exists public.jc_timeline_imports (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  file_hash text not null,
  source_format text not null default 'unknown',
  raw_storage_path text,
  raw_bytes integer not null default 0,
  raw_gzip_bytes integer not null default 0,
  track_count integer not null default 0,
  point_count integer not null default 0,
  first_day date,
  last_day date,
  imported_at timestamptz not null default now(),
  unique (user_id, file_hash)
);

create table if not exists public.jc_travel_tracks (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  client_id text not null,
  source text not null check (source in ('live', 'timeline')),
  mode text not null default 'unknown',
  started_at timestamptz not null,
  ended_at timestamptz not null,
  distance_m double precision not null default 0,
  point_count integer not null default 0,
  path text not null,
  min_lat double precision not null,
  min_lng double precision not null,
  max_lat double precision not null,
  max_lng double precision not null,
  import_hash text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (user_id, client_id)
);

create index if not exists jc_travel_tracks_started_idx
  on public.jc_travel_tracks (user_id, started_at desc);
create index if not exists jc_travel_tracks_bbox_idx
  on public.jc_travel_tracks (user_id, min_lat, max_lat, min_lng, max_lng);
create index if not exists jc_travel_tracks_updated_idx
  on public.jc_travel_tracks (user_id, updated_at);

alter table public.jc_timeline_imports enable row level security;
alter table public.jc_travel_tracks enable row level security;

drop policy if exists "jc timeline imports select own" on public.jc_timeline_imports;
create policy "jc timeline imports select own" on public.jc_timeline_imports
  for select to authenticated using (auth.uid() = user_id);
drop policy if exists "jc timeline imports insert own" on public.jc_timeline_imports;
create policy "jc timeline imports insert own" on public.jc_timeline_imports
  for insert to authenticated with check (auth.uid() = user_id);
drop policy if exists "jc timeline imports update own" on public.jc_timeline_imports;
create policy "jc timeline imports update own" on public.jc_timeline_imports
  for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);

drop policy if exists "jc travel tracks select own" on public.jc_travel_tracks;
create policy "jc travel tracks select own" on public.jc_travel_tracks
  for select to authenticated using (auth.uid() = user_id);
drop policy if exists "jc travel tracks insert own" on public.jc_travel_tracks;
create policy "jc travel tracks insert own" on public.jc_travel_tracks
  for insert to authenticated with check (auth.uid() = user_id);
drop policy if exists "jc travel tracks update own" on public.jc_travel_tracks;
create policy "jc travel tracks update own" on public.jc_travel_tracks
  for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);

-- Private bucket for gzipped original Timeline exports. Never public.
insert into storage.buckets (id, name, public, file_size_limit)
  values ('jc-timeline-backups', 'jc-timeline-backups', false, 52428800)
  on conflict (id) do nothing;

drop policy if exists "jc timeline backup select own" on storage.objects;
create policy "jc timeline backup select own" on storage.objects
  for select to authenticated
  using (bucket_id = 'jc-timeline-backups' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "jc timeline backup insert own" on storage.objects;
create policy "jc timeline backup insert own" on storage.objects
  for insert to authenticated
  with check (bucket_id = 'jc-timeline-backups' and (storage.foldername(name))[1] = auth.uid()::text);
drop policy if exists "jc timeline backup update own" on storage.objects;
create policy "jc timeline backup update own" on storage.objects
  for update to authenticated
  using (bucket_id = 'jc-timeline-backups' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'jc-timeline-backups' and (storage.foldername(name))[1] = auth.uid()::text);
