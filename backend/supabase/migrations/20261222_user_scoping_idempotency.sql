-- Vexora: per-user ownership, sessions, and chat idempotency.
-- Existing rows are intentionally left with NULL user_id: they cannot safely be
-- attributed to a user automatically. New application writes must always set user_id.

alter table public.messages
  add column if not exists user_id uuid references auth.users(id) on delete cascade,
  add column if not exists client_message_id text;

alter table public.memories
  add column if not exists user_id uuid references auth.users(id) on delete cascade;

create table if not exists public.chat_sessions (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  session_id text not null,
  title text not null default 'New chat',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (user_id, session_id)
);

-- Remove the old global memory-key uniqueness rule so each user can use the
-- same memory key independently. Existing NULL-owner rows remain legacy data.
alter table public.memories drop constraint if exists memories_key_key;
do $$
begin
  if not exists (
    select 1 from pg_constraint
    where conname = 'memories_user_id_key_unique'
      and conrelid = 'public.memories'::regclass
  ) then
    alter table public.memories
      add constraint memories_user_id_key_unique unique (user_id, key);
  end if;
end
$$;

-- A single request can create one user row and one assistant row. This unique
-- constraint prevents duplicate persistence when Android retries the same request.
do $$
begin
  if not exists (
    select 1 from pg_constraint
    where conname = 'messages_user_session_client_role_unique'
      and conrelid = 'public.messages'::regclass
  ) then
    alter table public.messages
      add constraint messages_user_session_client_role_unique
      unique (user_id, session_id, client_message_id, role);
  end if;
end
$$;

create index if not exists messages_user_session_created_idx
  on public.messages (user_id, session_id, created_at desc);

create index if not exists sessions_user_updated_idx
  on public.chat_sessions (user_id, updated_at desc);

-- Enable row-level security on all user-owned tables.
alter table public.chat_sessions enable row level security;
alter table public.messages enable row level security;
alter table public.memories enable row level security;

drop policy if exists "Users can read their own chat sessions" on public.chat_sessions;
create policy "Users can read their own chat sessions"
  on public.chat_sessions for select to authenticated
  using ((select auth.uid()) = user_id);

drop policy if exists "Users can insert their own chat sessions" on public.chat_sessions;
create policy "Users can insert their own chat sessions"
  on public.chat_sessions for insert to authenticated
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can update their own chat sessions" on public.chat_sessions;
create policy "Users can update their own chat sessions"
  on public.chat_sessions for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can read their own messages" on public.messages;
create policy "Users can read their own messages"
  on public.messages for select to authenticated
  using ((select auth.uid()) = user_id);

drop policy if exists "Users can insert their own messages" on public.messages;
create policy "Users can insert their own messages"
  on public.messages for insert to authenticated
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can read their own memories" on public.memories;
create policy "Users can read their own memories"
  on public.memories for select to authenticated
  using ((select auth.uid()) = user_id);

drop policy if exists "Users can insert their own memories" on public.memories;
create policy "Users can insert their own memories"
  on public.memories for insert to authenticated
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can update their own memories" on public.memories;
create policy "Users can update their own memories"
  on public.memories for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);
