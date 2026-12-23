-- Left behind by earlier versions when the last quote of a person was deleted. From now on the app removes them itself.
delete from person n where not exists (select from expression e where e.person_id = n.id);
