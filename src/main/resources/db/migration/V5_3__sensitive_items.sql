-- Sensitive items: shown as a padlock, without picture or details, until the viewer enters their own PIN.
-- Numbered 5.3 because V6 is taken by the people-grouping branch.
alter table media add column sensitive boolean not null default false;
create index ix_media_sensitive on media (id) where sensitive;

-- BCrypt hash of the PIN that unlocks sensitive items; null until the user chooses one.
alter table users add column pin_hash varchar(255);
