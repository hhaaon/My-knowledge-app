-- Written by the research agent, never by the user, so it is kept apart from their own notes.
create table person_profile (
    person_id  bigint primary key references person on delete cascade,
    status     text not null check (status in ('RUNNING', 'DONE', 'FAILED')),
    summary    text,
    error      text,
    updated_at timestamptz not null
);
