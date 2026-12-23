-- The quote shown on each day, so that it is the same on every device and none returns before all have had a turn.
create table daily_quote (
    day           date primary key,
    expression_id bigint not null references expression on delete cascade
);
create index daily_quote_expression_idx on daily_quote (expression_id);
