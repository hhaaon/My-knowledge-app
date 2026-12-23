-- Devices of the owner that are told when somebody sends feedback. Shared, because others cause the message.
create table push_device (
    endpoint   text primary key,   -- the address its browser maker gave it
    account_id bigint not null references account on delete cascade,
    created_at timestamptz not null default now()
);
create index push_device_account_idx on push_device (account_id);
-- Proves to the browser makers that messages come from this app. Made on first use; devices are bound to it.
create table push_key (
    id          boolean primary key default true check (id),
    private_key text not null,
    public_key  text not null
);
