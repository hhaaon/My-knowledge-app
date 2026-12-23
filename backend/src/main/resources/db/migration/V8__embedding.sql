-- The meaning of a stored text as numbers, so that ideas can be found by meaning. Derived data: it can be emptied at any time.
create table embedding (
    model  text not null,
    hash   text not null,
    vector real[] not null,
    primary key (model, hash)
);
