-- A connection the user made between two principles. It has no direction, so the smaller id always comes first.
create table principle_connection (
    a_id       bigint not null references principle on delete cascade,
    b_id       bigint not null references principle on delete cascade,
    note       text not null default '',
    created_at timestamptz not null default now(),
    primary key (a_id, b_id),
    check (a_id < b_id)
);
create index principle_connection_b_idx on principle_connection (b_id);
