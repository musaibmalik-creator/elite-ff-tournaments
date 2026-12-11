-- ESPORTX customer support chat
create schema if not exists private;

create or replace function private.is_support_admin()
returns boolean language sql stable security definer set search_path = ''
as $$
  select exists (
    select 1 from public.profiles p
    where p.id = (select auth.uid()) and p.role = 'admin'
  );
$$;
revoke all on function private.is_support_admin() from public;
grant usage on schema private to authenticated;
grant execute on function private.is_support_admin() to authenticated;

create table if not exists public.support_conversations (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  status text not null default 'open' check (status in ('open','needs_admin','closed')),
  subject text not null default 'Customer Support',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  last_message_at timestamptz not null default now(),
  escalated_at timestamptz
);
create index if not exists support_conversations_user_last_idx on public.support_conversations(user_id,last_message_at desc);
create index if not exists support_conversations_status_last_idx on public.support_conversations(status,last_message_at desc);

create table if not exists public.support_messages (
  id uuid primary key default gen_random_uuid(),
  conversation_id uuid not null references public.support_conversations(id) on delete cascade,
  sender_id uuid references auth.users(id) on delete set null,
  sender_role text not null check (sender_role in ('user','assistant','admin')),
  content text not null check (char_length(content) between 1 and 4000),
  created_at timestamptz not null default now()
);
create index if not exists support_messages_conversation_created_idx on public.support_messages(conversation_id,created_at asc);

alter table public.support_conversations enable row level security;
alter table public.support_messages enable row level security;
revoke all on public.support_conversations from anon;
revoke all on public.support_messages from anon;
grant select,update on public.support_conversations to authenticated;
grant select,insert on public.support_messages to authenticated;

drop policy if exists "Users and admins can read support conversations" on public.support_conversations;
create policy "Users and admins can read support conversations" on public.support_conversations
for select to authenticated using (user_id=(select auth.uid()) or (select private.is_support_admin()));

drop policy if exists "Admins can update support conversations" on public.support_conversations;
create policy "Admins can update support conversations" on public.support_conversations
for update to authenticated using ((select private.is_support_admin()))
with check ((select private.is_support_admin()));

drop policy if exists "Users and admins can read support messages" on public.support_messages;
create policy "Users and admins can read support messages" on public.support_messages
for select to authenticated using (
  exists(select 1 from public.support_conversations c where c.id=support_messages.conversation_id
    and (c.user_id=(select auth.uid()) or (select private.is_support_admin())))
);

drop policy if exists "Admins can reply in support conversations" on public.support_messages;
create policy "Admins can reply in support conversations" on public.support_messages
for insert to authenticated with check (
  sender_role='admin' and sender_id=(select auth.uid()) and (select private.is_support_admin())
  and exists(select 1 from public.support_conversations c where c.id=support_messages.conversation_id)
);
