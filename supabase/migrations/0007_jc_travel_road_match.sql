-- Road-snapped coverage geometry flag for Jupiter Connect travel tracks.
-- The path column already stores the polyline; this only lets devices avoid
-- re-matching a track after it has been snapped to OSM road geometry.

alter table public.jc_travel_tracks
  add column if not exists road_matched boolean not null default false;
