-- Qayyed (قَيِّد) PostgreSQL schema for Supabase. Run in the SQL editor.
create extension if not exists "pgcrypto";

create table merchants (
  id uuid primary key default gen_random_uuid(),
  owner_user_id uuid not null unique references auth.users(id) on delete cascade,
  phone text not null unique,
  shop_name text not null,
  business_type text,
  country text,
  base_currency text not null default 'YER' check (base_currency in ('YER','EGP','SAR','AED','USD')),
  plan text not null default 'free' check (plan in ('free','pro','business')),
  plan_expires_at timestamptz,
  last_active_at timestamptz default now(),
  created_at timestamptz not null default now()
);

create table customers (
  id uuid primary key default gen_random_uuid(),
  merchant_id uuid not null references merchants(id) on delete cascade,
  kind text not null default 'customer' check (kind in ('customer','supplier')),
  name text not null,
  phone text,
  notes text,
  deleted_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index on customers (merchant_id, kind);

-- direction: 'gave' = اعطيت / عليه (they owe you more), 'took' = اخذت / له (payment received)
create table transactions (
  id uuid primary key default gen_random_uuid(),
  merchant_id uuid not null references merchants(id) on delete cascade,
  customer_id uuid not null references customers(id) on delete cascade,
  direction text not null check (direction in ('gave','took')),
  amount numeric(18,2) not null check (amount > 0),
  currency text not null check (currency in ('YER','EGP','SAR','AED','USD')),
  description text,
  tx_date date not null default current_date,
  due_date date,
  photo_path text,
  created_by uuid references auth.users(id),
  deleted_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index on transactions (merchant_id, customer_id, tx_date);

create table audit_log (
  id bigserial primary key,
  merchant_id uuid not null references merchants(id) on delete cascade,
  transaction_id uuid,
  action text not null check (action in ('create','update','delete')),
  actor uuid references auth.users(id),
  before jsonb, after jsonb,
  at timestamptz not null default now()
);

create table staff_permissions (
  id uuid primary key default gen_random_uuid(),
  merchant_id uuid not null references merchants(id) on delete cascade,
  staff_user_id uuid references auth.users(id),
  phone text not null,
  name text,
  role text not null default 'cashier' check (role in ('cashier','manager')),
  can_add_transactions boolean not null default true,
  can_delete_transactions boolean not null default false,
  can_view_totals boolean not null default false,
  created_at timestamptz not null default now(),
  unique (merchant_id, phone)
);

create table subscriptions (
  id uuid primary key default gen_random_uuid(),
  merchant_id uuid not null references merchants(id) on delete cascade,
  plan text not null check (plan in ('pro','business')),
  period text not null check (period in ('monthly','yearly')),
  amount_usd numeric(8,2) not null,
  status text not null default 'pending' check (status in ('pending','active','expired','canceled')),
  provider text check (provider in ('stripe','paymob','moyasar','manual')),
  provider_ref text,
  starts_at timestamptz, ends_at timestamptz,
  created_at timestamptz not null default now()
);

create table payment_receipts (
  id uuid primary key default gen_random_uuid(),
  merchant_id uuid not null references merchants(id) on delete cascade,
  subscription_id uuid references subscriptions(id) on delete set null,
  method text not null check (method in ('kuraimi','jawwali','onecash','vodafone_cash','instapay')),
  amount numeric(18,2), currency text,
  receipt_path text not null,
  status text not null default 'pending' check (status in ('pending','approved','rejected')),
  reviewed_by uuid references auth.users(id), reviewed_at timestamptz,
  created_at timestamptz not null default now()
);

create table admins (user_id uuid primary key references auth.users(id) on delete cascade);

-- ---------- Row Level Security ----------
create or replace function my_merchant_ids() returns setof uuid language sql stable security definer as $$
  select id from merchants where owner_user_id = auth.uid()
  union select merchant_id from staff_permissions where staff_user_id = auth.uid()
$$;
create or replace function is_admin() returns boolean language sql stable security definer as $$
  select exists (select 1 from admins where user_id = auth.uid())
$$;

alter table merchants enable row level security;
alter table customers enable row level security;
alter table transactions enable row level security;
alter table audit_log enable row level security;
alter table staff_permissions enable row level security;
alter table subscriptions enable row level security;
alter table payment_receipts enable row level security;
alter table admins enable row level security;

create policy m_sel on merchants for select using (id in (select my_merchant_ids()) or is_admin());
create policy m_ins on merchants for insert with check (owner_user_id = auth.uid());
create policy m_upd on merchants for update using (owner_user_id = auth.uid() or is_admin());

create policy c_all on customers for all using (merchant_id in (select my_merchant_ids()))
  with check (merchant_id in (select my_merchant_ids()));

create policy t_sel on transactions for select using (merchant_id in (select my_merchant_ids()));
create policy t_ins on transactions for insert with check (merchant_id in (select my_merchant_ids()));
-- staff can add only; update/delete need owner or explicit permission
create policy t_upd on transactions for update using (
  merchant_id in (select id from merchants where owner_user_id = auth.uid())
  or exists (select 1 from staff_permissions s where s.merchant_id = transactions.merchant_id
             and s.staff_user_id = auth.uid() and s.can_delete_transactions));
create policy t_del on transactions for delete using (
  merchant_id in (select id from merchants where owner_user_id = auth.uid()));

create policy a_sel on audit_log for select using (merchant_id in (select id from merchants where owner_user_id = auth.uid()));
create policy a_ins on audit_log for insert with check (merchant_id in (select my_merchant_ids()));

create policy sp_owner on staff_permissions for all using (merchant_id in (select id from merchants where owner_user_id = auth.uid()))
  with check (merchant_id in (select id from merchants where owner_user_id = auth.uid()));
create policy sp_self on staff_permissions for select using (staff_user_id = auth.uid());

create policy s_sel on subscriptions for select using (merchant_id in (select id from merchants where owner_user_id = auth.uid()) or is_admin());
create policy s_ins on subscriptions for insert with check (merchant_id in (select id from merchants where owner_user_id = auth.uid()) and status = 'pending');
create policy s_admin on subscriptions for update using (is_admin());

create policy r_sel on payment_receipts for select using (merchant_id in (select id from merchants where owner_user_id = auth.uid()) or is_admin());
create policy r_ins on payment_receipts for insert with check (merchant_id in (select id from merchants where owner_user_id = auth.uid()) and status = 'pending');
create policy r_admin on payment_receipts for update using (is_admin());

-- Free plan limit enforced server-side too: max 30 customers
create or replace function enforce_customer_limit() returns trigger language plpgsql as $$
begin
  if (select plan from merchants where id = new.merchant_id) = 'free'
     and (select count(*) from customers where merchant_id = new.merchant_id and deleted_at is null) >= 30 then
    raise exception 'FREE_PLAN_LIMIT_30_CUSTOMERS';
  end if;
  return new;
end $$;
create trigger customers_limit before insert on customers for each row execute function enforce_customer_limit();

-- Admin KPIs (call via rpc from the super admin panel)
create or replace function admin_kpis() returns json language sql stable security definer as $$
  select case when not is_admin() then null else json_build_object(
    'merchants', (select count(*) from merchants),
    'dau', (select count(*) from merchants where last_active_at > now() - interval '1 day'),
    'mau', (select count(*) from merchants where last_active_at > now() - interval '30 days'),
    'mrr_usd', (select coalesce(sum(case period when 'monthly' then amount_usd else amount_usd/12 end),0)
                from subscriptions where status = 'active'),
    'gmv', (select coalesce(sum(amount),0) from transactions where deleted_at is null),
    'pending_receipts', (select count(*) from payment_receipts where status = 'pending')) end
$$;

-- Storage buckets (create in dashboard): 'invoices', 'receipts' with RLS by merchant folder.

-- In-app feedback from merchants
create table feedback (
  id uuid primary key default gen_random_uuid(),
  merchant_id uuid not null references merchants(id) on delete cascade,
  message text not null check (length(message) between 3 and 2000),
  created_at timestamptz not null default now()
);
alter table feedback enable row level security;
create policy fb_ins on feedback for insert with check (merchant_id in (select id from merchants where owner_user_id = auth.uid()));
create policy fb_admin on feedback for select using (is_admin());
