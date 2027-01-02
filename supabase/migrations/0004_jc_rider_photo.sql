-- Rider profile photo cloud backup for Jupiter Connect.
-- Run in the Supabase SQL Editor for project rkmouoglorsnijmemmcd:
--   supabase db push   (or paste this file into the SQL editor)
-- One small (80x80 JPEG) base64 document per user. RLS keeps every user to
-- their own row, so only the publishable anon key is needed on the phone.

create table if not exists public.jc_rider_photo (
  user_id uuid primary key default auth.uid() references auth.users(id) on delete cascade,
  data_base64 text not null,
  updated_at timestamptz not null default now()
);
alter table public.jc_rider_photo enable row level security;
drop policy if exists "jc rider photo select own" on public.jc_rider_photo;
create policy "jc rider photo select own" on public.jc_rider_photo
  for select to authenticated using (auth.uid() = user_id);
drop policy if exists "jc rider photo insert own" on public.jc_rider_photo;
create policy "jc rider photo insert own" on public.jc_rider_photo
  for insert to authenticated with check (auth.uid() = user_id);
drop policy if exists "jc rider photo update own" on public.jc_rider_photo;
create policy "jc rider photo update own" on public.jc_rider_photo
  for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);
