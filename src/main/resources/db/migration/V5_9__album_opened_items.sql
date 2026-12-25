-- Items of other owners that an admin shows to everyone an album is shared with. The album owner's own need no entry.
-- Numbered 5.9 because V6 is taken by the people-grouping branch.
create table album_opened_items (
    album_id uuid not null references albums (id) on delete cascade,
    media_id uuid not null references media (id) on delete cascade,
    primary key (album_id, media_id)
);
create index ix_album_opened_items_media_id on album_opened_items (media_id);
