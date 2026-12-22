-- Vexora database schema for new installations.
-- Existing installations should apply migrations in backend/supabase/migrations.

create extension if not exists pgcrypto;

create table if not exists public.messages (
    id uuid primary key default gen_random_uuid(),
    user_id uuid references auth.users(id) on delete cascade,
    session_id text not null,
    client_message_id text,
    role text not null check (role in ('user', 'assistant')),
    content text not null,
    created_at timestamptz not null default now(),
    unique (user_id, session_id, client_message_id, role)
);

create table if not exists public.memories (
    id uuid primary key default gen_random_uuid(),
    user_id uuid references auth.users(id) on delete cascade,
    key text not null,
    value text not null,
    updated_at timestamptz not null default now(),
    unique (user_id, key)
);

create table if not exists public.chat_sessions (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references auth.users(id) on delete cascade,
    session_id text not null,
    title text not null default 'New chat',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (user_id, session_id)
);

create index if not exists messages_user_session_created_idx
    on public.messages (user_id, session_id, created_at desc);
create index if not exists sessions_user_updated_idx
    on public.chat_sessions (user_id, updated_at desc);

alter table public.messages enable row level security;
alter table public.memories enable row level security;
alter table public.chat_sessions enable row level security;

drop policy if exists "Users can read their own messages" on public.messages;
create policy "Users can read their own messages" on public.messages
    for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists "Users can insert their own messages" on public.messages;
create policy "Users can insert their own messages" on public.messages
    for insert to authenticated with check ((select auth.uid()) = user_id);

drop policy if exists "Users can read their own memories" on public.memories;
create policy "Users can read their own memories" on public.memories
    for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists "Users can insert their own memories" on public.memories;
create policy "Users can insert their own memories" on public.memories
    for insert to authenticated with check ((select auth.uid()) = user_id);
drop policy if exists "Users can update their own memories" on public.memories;
create policy "Users can update their own memories" on public.memories
    for update to authenticated using ((select auth.uid()) = user_id)
    with check ((select auth.uid()) = user_id);

drop policy if exists "Users can read their own chat sessions" on public.chat_sessions;
create policy "Users can read their own chat sessions" on public.chat_sessions
    for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists "Users can insert their own chat sessions" on public.chat_sessions;
create policy "Users can insert their own chat sessions" on public.chat_sessions
    for insert to authenticated with check ((select auth.uid()) = user_id);
drop policy if exists "Users can update their own chat sessions" on public.chat_sessions;
create policy "Users can update their own chat sessions" on public.chat_sessions
    for update to authenticated using ((select auth.uid()) = user_id)
    with check ((select auth.uid()) = user_id);
