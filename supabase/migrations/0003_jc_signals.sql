-- Signal timing data (junctions + learned samples) for Jupiter Connect.
-- Run in the Supabase SQL Editor for project rkmouoglorsnijmemmcd:
--   supabase db push   (or paste this file into the SQL editor)
-- One JSON document per user, same shape as jc_app_state. RLS keeps every
-- user to their own row.

create table if not exists public.jc_signal_data (
  user_id uuid primary key default auth.uid() references auth.users(id) on delete cascade,
  details jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);
alter table public.jc_signal_data enable row level security;
drop policy if exists "jc signal data select own" on public.jc_signal_data;
create policy "jc signal data select own" on public.jc_signal_data
  for select to authenticated using (auth.uid() = user_id);
drop policy if exists "jc signal data insert own" on public.jc_signal_data;
create policy "jc signal data insert own" on public.jc_signal_data
  for insert to authenticated with check (auth.uid() = user_id);
drop policy if exists "jc signal data update own" on public.jc_signal_data;
create policy "jc signal data update own" on public.jc_signal_data
  for update to authenticated using (auth.uid() = user_id) with check (auth.uid() = user_id);
