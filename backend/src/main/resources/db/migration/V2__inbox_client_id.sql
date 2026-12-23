-- Chosen by the device that captured the item, so sending it again cannot store it twice.
alter table inbox_item add column client_id uuid unique;
