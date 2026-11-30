-- =====================================================================
-- PratyushTube family sync - paste this whole file into
-- Supabase Dashboard -> SQL Editor -> New query -> Run
-- Safe to run more than once.
-- =====================================================================

-- "Today" is decided by the SERVER (not the phone), so changing a phone's clock
-- cannot reset the daily counter. Change the time zone below if you are not in India.
create or replace function public.fs_today()
returns text
language sql
stable
as $$ select to_char(now() at time zone 'Asia/Kolkata', 'YYYY-MM-DD') $$;

-- 1) Table -------------------------------------------------------------
create table if not exists public.family_state (
  family_id     text    primary key,
  "date"        text    not null default public.fs_today(),
  watched_count integer not null default 0,
  daily_limit   integer not null default 2    check (daily_limit between 1 and 10),
  pin           text    not null default '1234' check (pin ~ '^[0-9]{4}$'),
  random_mode   boolean not null default false,
  videos_json   text    not null default '[]'
);

-- Watch history (added in v2; safe on existing installs): entryId -> {"c": count, "t": last watched epoch}
alter table public.family_state
  add column if not exists watch_history jsonb not null default '{}'::jsonb;

-- 2) Row Level Security: phones may READ (needed for Realtime), never write directly.
alter table public.family_state enable row level security;

drop policy if exists "anon can read family_state" on public.family_state;
create policy "anon can read family_state"
  on public.family_state for select
  to anon, authenticated
  using (true);

revoke insert, update, delete on public.family_state from anon, authenticated;

-- 3) Atomic functions (SECURITY DEFINER = the only way phones can change data) --

-- Creates the row if missing and rolls the day over (count -> 0) if the date is old.
create or replace function public.fs_get_or_create(p_family_id text)
returns public.family_state
language plpgsql
security definer
set search_path = public
as $$
declare
  r public.family_state;
  t text := public.fs_today();
begin
  if p_family_id is null or length(trim(p_family_id)) < 3 or length(p_family_id) > 64 then
    raise exception 'family_id must be 3-64 characters';
  end if;

  insert into public.family_state (family_id, "date")
  values (p_family_id, t)
  on conflict (family_id) do nothing;

  update public.family_state
     set watched_count = 0, "date" = t
   where family_id = p_family_id and "date" <> t
  returning * into r;

  if not found then
    select * into r from public.family_state where family_id = p_family_id;
  end if;
  return r;
end;
$$;

-- +1 watched video and remember WHICH video. ONE atomic UPDATE, so 4 phones finishing
-- at once never lose a count. (The old one-argument version is removed first.)
drop function if exists public.fs_increment(text);

create or replace function public.fs_increment(p_family_id text, p_entry_id text default null)
returns public.family_state
language plpgsql
security definer
set search_path = public
as $$
declare
  r public.family_state;
  t text := public.fs_today();
begin
  perform public.fs_get_or_create(p_family_id);
  update public.family_state
     set watched_count = case when "date" = t then watched_count + 1 else 1 end,
         "date" = t,
         watch_history = case
           when p_entry_id is null or length(p_entry_id) > 64 then watch_history
           else jsonb_set(
                  watch_history,
                  array[p_entry_id],
                  jsonb_build_object(
                    'c', coalesce((watch_history -> p_entry_id ->> 'c')::int, 0) + 1,
                    't', extract(epoch from now())::bigint
                  ),
                  true)
         end
   where family_id = p_family_id
  returning * into r;
  return r;
end;
$$;

-- +1 bonus video for today (lowers the counter by one, never below -10).
create or replace function public.fs_add_bonus(p_family_id text)
returns public.family_state
language plpgsql
security definer
set search_path = public
as $$
declare
  r public.family_state;
  t text := public.fs_today();
begin
  perform public.fs_get_or_create(p_family_id);
  update public.family_state
     set watched_count = case when "date" = t then greatest(watched_count - 1, -10) else -1 end,
         "date" = t
   where family_id = p_family_id
  returning * into r;
  return r;
end;
$$;

-- Reset today's counter to 0.
create or replace function public.fs_reset_count(p_family_id text)
returns public.family_state
language plpgsql
security definer
set search_path = public
as $$
declare
  r public.family_state;
  t text := public.fs_today();
begin
  perform public.fs_get_or_create(p_family_id);
  update public.family_state
     set watched_count = 0, "date" = t
   where family_id = p_family_id
  returning * into r;
  return r;
end;
$$;

-- Update any subset of settings (NULL = leave unchanged).
create or replace function public.fs_update_settings(
  p_family_id text,
  p_limit     integer default null,
  p_pin       text    default null,
  p_random    boolean default null,
  p_videos    text    default null
)
returns public.family_state
language plpgsql
security definer
set search_path = public
as $$
declare
  r public.family_state;
begin
  perform public.fs_get_or_create(p_family_id);
  update public.family_state
     set daily_limit = coalesce(p_limit,  daily_limit),
         pin         = coalesce(p_pin,    pin),
         random_mode = coalesce(p_random, random_mode),
         videos_json = coalesce(p_videos, videos_json)
   where family_id = p_family_id
  returning * into r;
  return r;
end;
$$;

-- 4) Permissions for the phones (anon key) ------------------------------
revoke all on function public.fs_get_or_create(text) from public;
revoke all on function public.fs_increment(text, text) from public;
revoke all on function public.fs_add_bonus(text) from public;
revoke all on function public.fs_reset_count(text) from public;
revoke all on function public.fs_update_settings(text, integer, text, boolean, text) from public;

grant execute on function public.fs_today() to anon, authenticated;
grant execute on function public.fs_get_or_create(text) to anon, authenticated;
grant execute on function public.fs_increment(text, text) to anon, authenticated;
grant execute on function public.fs_add_bonus(text) to anon, authenticated;
grant execute on function public.fs_reset_count(text) to anon, authenticated;
grant execute on function public.fs_update_settings(text, integer, text, boolean, text) to anon, authenticated;

-- 5) Realtime ------------------------------------------------------------
alter table public.family_state replica identity full;

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
     where pubname = 'supabase_realtime'
       and schemaname = 'public'
       and tablename = 'family_state'
  ) then
    alter publication supabase_realtime add table public.family_state;
  end if;
end $$;

-- Make the API pick up the new column/function immediately
notify pgrst, 'reload schema';

-- 6) Create your family row (change the id if you like; it must match the app) --
select public.fs_get_or_create('PRATYUSH_HOME');
