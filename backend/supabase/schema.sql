-- Vexora backend schema.
-- Run this in the Supabase SQL Editor or through your migration workflow.

create extension if not exists pgcrypto;

create table if not exists public.messages (
    id uuid primary key default gen_random_uuid(),
    session_id text not null,
    role text not null check (role in ('user', 'assistant')),
    content text not null,
    created_at timestamptz default now()
);

create table if not exists public.memories (
    id uuid primary key default gen_random_uuid(),
    key text unique not null,
    value text not null,
    updated_at timestamptz default now()
);

create index if not exists messages_session_created_at_idx
    on public.messages (session_id, created_at desc);

alter table public.messages enable row level security;
alter table public.memories enable row level security;
