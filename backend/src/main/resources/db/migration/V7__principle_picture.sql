-- A generated picture for a principle. WAITING may still hold the previous picture; REMOVED means the user wants none.
create table principle_picture (
    principle_id bigint primary key references principle on delete cascade,
    status       text not null check (status in ('WAITING', 'DONE', 'FAILED', 'REMOVED')),
    scene        text,
    jpeg         bytea,
    error        text,
    updated_at   timestamptz not null default now()
);
