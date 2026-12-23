-- People can also report an error in the app itself, or suggest an improvement. The comment then holds what they wrote.
alter table report drop constraint report_kind_check;
alter table report add constraint report_kind_check check (kind in
    ('ANSWER', 'WORDING', 'CONNECTIONS', 'PICTURE', 'KEY_POINTS', 'DOCUMENT_IDEA', 'PROBLEM', 'SUGGESTION'));
