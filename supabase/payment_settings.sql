create table if not exists public.payment_settings (
  id boolean primary key default true check (id = true),
  upi_id text not null default 'elightffarena@ptaxis'
    check (char_length(trim(upi_id)) between 3 and 120),
  qr_image_data text,
  updated_at timestamptz not null default now(),
  updated_by uuid references auth.users(id) on delete set null
);
alter table public.payment_settings enable row level security;
grant select, insert, update on public.payment_settings to authenticated;
drop policy if exists "Authenticated users can read payment settings" on public.payment_settings;
create policy "Authenticated users can read payment settings"
on public.payment_settings for select to authenticated
using ((select auth.uid()) is not null);
drop policy if exists "Only admins can insert payment settings" on public.payment_settings;
create policy "Only admins can insert payment settings"
on public.payment_settings for insert to authenticated
with check (exists (select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin'));
drop policy if exists "Only admins can update payment settings" on public.payment_settings;
create policy "Only admins can update payment settings"
on public.payment_settings for update to authenticated
using (exists (select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin'))
with check (exists (select 1 from public.profiles p where p.id=(select auth.uid()) and p.role='admin'));
insert into public.payment_settings (id,upi_id)
values (true,'elightffarena@ptaxis')
on conflict (id) do nothing;