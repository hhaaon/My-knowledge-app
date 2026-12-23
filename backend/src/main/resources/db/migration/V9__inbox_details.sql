-- What another app, such as a book reader, already knows about an idea. Only fills in the form when it is filed.
alter table inbox_item
    add column comment             text,
    add column locator             text,
    add column source_type         text check (source_type in ('BOOK', 'VIDEO', 'COURSE', 'X_POST', 'ARTICLE', 'OTHER')),
    add column source_title        text,
    add column source_url          text,
    add column principle_title     text,
    add column principle_statement text,
    add check ((source_type is null) = (source_title is null));
