-- PREPARING: the model makes a table of contents. CHOOSING: waits until the user has chosen what to read.
alter table document drop constraint document_status_check;
alter table document add constraint document_status_check check (status in ('PREPARING', 'CHOOSING', 'READING', 'DONE'));
-- Where the chapters come from: the file itself, headings in its text, or the model. Empty without chapters.
alter table document add column contents text check (contents in ('FILE', 'HEADINGS', 'MODEL'));

create table document_chapter (
    document_id bigint not null references document on delete cascade,
    number      int not null,
    title       text not null,
    primary key (document_id, number)
);

-- Lines that may be headings, until the model has sorted them. The position counts from the start of the document.
create table document_heading (
    document_id bigint not null references document on delete cascade,
    position    int not null,
    title       text not null,
    primary key (document_id, position)
);

alter table document_section add column chapter int;
-- Sections of chapters that were not chosen stay, so that they can be read later.
alter table document_section add column wanted boolean not null default true;
