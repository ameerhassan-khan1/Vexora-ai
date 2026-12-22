-- Vexora country-coded identity and owner-controlled device approval.
-- Device/location data is collected only through explicit in-app consent.
create extension if not exists pgcrypto;

create table if not exists public.user_profiles (
  user_id uuid primary key references auth.users(id) on delete cascade,
  country_code text not null check (country_code ~ '^[A-Z]{2}$'),
  vexora_id text not null unique,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create or replace function public.assign_vexora_id()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if new.vexora_id is null or length(trim(new.vexora_id)) = 0 then
    new.vexora_id := 'VX-' || upper(new.country_code) || '-' ||
      upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10));
  end if;
  if TG_OP = 'UPDATE' and new.country_code is distinct from old.country_code then
    new.vexora_id := 'VX-' || upper(new.country_code) || '-' ||
      upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10));
  end if;
  new.country_code := upper(new.country_code);
  new.updated_at := now();
  return new;
end;
$$;

revoke all on function public.assign_vexora_id() from public, anon, authenticated;
drop trigger if exists user_profiles_assign_vexora_id on public.user_profiles;
create trigger user_profiles_assign_vexora_id
before insert or update of country_code on public.user_profiles
for each row execute function public.assign_vexora_id();

create table if not exists public.device_access_requests (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  device_id text not null check (length(device_id) between 8 and 128),
  device_name text not null default 'Android device',
  android_version text,
  app_version text,
  battery_percent smallint check (battery_percent between 0 and 100),
  is_charging boolean,
  country_code text check (country_code is null or country_code ~ '^[A-Za-z]{2}$'),
  location_latitude double precision,
  location_longitude double precision,
  location_accuracy_m double precision,
  location_consent boolean not null default false,
  status text not null default 'pending'
    check (status in ('pending', 'approved', 'rejected', 'revoked')),
  requested_at timestamptz not null default now(),
  reviewed_at timestamptz,
  reviewed_by uuid references auth.users(id),
  updated_at timestamptz not null default now(),
  unique (user_id, device_id),
  constraint location_requires_consent check (
    (location_consent and location_latitude is not null and location_longitude is not null)
    or
    (not location_consent and location_latitude is null and location_longitude is null and location_accuracy_m is null)
  )
);

create index if not exists device_access_requests_status_requested_idx
  on public.device_access_requests(status, requested_at desc);
create index if not exists device_access_requests_user_idx
  on public.device_access_requests(user_id, updated_at desc);

alter table public.user_profiles enable row level security;
alter table public.device_access_requests enable row level security;

-- No client policies: all profile/device authorization writes are mediated by the
-- authenticated FastAPI backend using its server-side Supabase key.
revoke all on public.user_profiles from anon, authenticated;
revoke all on public.device_access_requests from anon, authenticated;
grant select, insert, update, delete on public.user_profiles to service_role;
grant select, insert, update, delete on public.device_access_requests to service_role;
