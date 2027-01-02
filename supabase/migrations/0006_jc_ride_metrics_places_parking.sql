-- Complete Jupiter Connect ride backup + parking photo storage.
-- Apply to project rkmouoglorsnijmemmcd after 0005_jc_travel.sql.
-- All columns are nullable/defaulted so old clients and old rows keep working.

alter table public.jc_rides
  add column if not exists trip_mileage_kmpl integer not null default 0,
  add column if not exists overspeed_ms bigint not null default 0,
  add column if not exists overspeed_max_kmh integer not null default 0,
  add column if not exists harsh_brake_count integer not null default 0,
  add column if not exists harsh_accel_count integer not null default 0,
  add column if not exists eco_mode_ms bigint not null default 0,
  add column if not exists power_mode_ms bigint not null default 0,
  add column if not exists cold_heavy_throttle_ms bigint not null default 0,
  add column if not exists iss_ms bigint not null default 0,
  add column if not exists start_battery_min_v double precision not null default 0,
  add column if not exists cruise_rpm_per_kmh double precision not null default 0,
  add column if not exists zero_to_sixty_raw integer not null default 0,
  add column if not exists max_engine_temp_c integer not null default 0,
  add column if not exists cluster_avg_speed_kmh integer not null default 0,
  add column if not exists inj_vol_delta integer not null default 0,
  add column if not exists engine_run_delta integer not null default 0,
  add column if not exists dist_trav_delta integer not null default 0,
  add column if not exists inj_time_max integer not null default 0,
  add column if not exists isg_blink_max integer not null default 0,
  add column if not exists ota_max integer not null default 0,
  add column if not exists from_lat double precision,
  add column if not exists from_lng double precision,
  add column if not exists from_place text,
  add column if not exists to_lat double precision,
  add column if not exists to_lng double precision,
  add column if not exists to_place text;

create index if not exists jc_rides_started_at_idx
  on public.jc_rides (user_id, started_at desc);

-- Parking photos are private; the app stores the object path in jc_app_state.
insert into storage.buckets (id, name, public, file_size_limit)
  values ('jc-parking-photos', 'jc-parking-photos', false, 10485760)
  on conflict (id) do nothing;

drop policy if exists "jc parking photo select own" on storage.objects;
create policy "jc parking photo select own" on storage.objects
  for select to authenticated
  using (bucket_id = 'jc-parking-photos' and (storage.foldername(name))[1] = auth.uid()::text);

drop policy if exists "jc parking photo insert own" on storage.objects;
create policy "jc parking photo insert own" on storage.objects
  for insert to authenticated
  with check (bucket_id = 'jc-parking-photos' and (storage.foldername(name))[1] = auth.uid()::text);

drop policy if exists "jc parking photo update own" on storage.objects;
create policy "jc parking photo update own" on storage.objects
  for update to authenticated
  using (bucket_id = 'jc-parking-photos' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'jc-parking-photos' and (storage.foldername(name))[1] = auth.uid()::text);
