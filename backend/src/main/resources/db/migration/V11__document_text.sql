-- The text now stays after it is read, so that every passage can be shown where it stands in the document.
alter table document_section add column read boolean not null default false;

-- Where the passage is in the text of its section. Empty for documents read before this, whose text is gone.
alter table document_idea add column starts_at int;
alter table document_idea add column ends_at int;
