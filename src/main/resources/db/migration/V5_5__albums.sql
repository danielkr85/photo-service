-- Themed albums: pages of photos, videos, stickers and text, shared with groups or people, with music.
-- Numbered 5.5 because V6 is taken by the people-grouping branch. That branch's V6 redefines
-- ck_processing_jobs_kind: it must keep 'PLAYBACK' when the two are merged.

-- ALBUM_VIEWER: sees only the albums shared with them.
alter table users drop constraint ck_users_role;
alter table users add constraint ck_users_role
    check (role in ('ALBUM_VIEWER', 'USER', 'ADMIN'));

create table albums (
    id          uuid primary key,
    owner_id    bigint                      not null,
    title       varchar(150)                not null,
    description varchar(2000),
    theme       varchar(40)                 not null,
    -- The layout: backgrounds and positioned elements per page (AlbumPageDto).
    pages       jsonb                       not null,
    music_kind  varchar(10)                 not null,
    music_tune  varchar(40),
    -- Goes up with every change to the content: a save based on an older version is refused.
    version     integer                     not null,
    created_at  timestamp(6) with time zone not null,
    updated_at  timestamp(6) with time zone not null,
    constraint fk_albums_owner foreign key (owner_id) references users (id),
    constraint ck_albums_music_kind check (music_kind in ('NONE', 'TUNE', 'SONGS')),
    constraint ck_albums_music_tune check (music_kind <> 'TUNE' or music_tune is not null)
);
create index ix_albums_owner_id on albums (owner_id);

-- The items placed on the pages. Sharing an album opens those of them that belong to the album's owner.
create table album_items (
    album_id uuid not null references albums (id) on delete cascade,
    media_id uuid not null references media (id) on delete cascade,
    primary key (album_id, media_id)
);
create index ix_album_items_media_id on album_items (media_id);

create table album_group_grants (
    album_id uuid   not null references albums (id) on delete cascade,
    group_id bigint not null references user_groups (id) on delete cascade,
    primary key (album_id, group_id)
);
create index ix_album_group_grants_group_id on album_group_grants (group_id);

create table album_user_grants (
    album_id uuid   not null references albums (id) on delete cascade,
    user_id  bigint not null references users (id) on delete cascade,
    primary key (album_id, user_id)
);
create index ix_album_user_grants_user_id on album_user_grants (user_id);

-- Uploaded music. upload_id is the S3 multipart upload while the file is still being sent, null afterwards.
create table album_songs (
    id         uuid primary key,
    album_id   uuid                        not null references albums (id) on delete cascade,
    filename   varchar(255)                not null,
    s3_key     varchar(255)                not null,
    mime_type  varchar(100)                not null,
    size_bytes bigint                      not null,
    upload_id  varchar(1024),
    created_at timestamp(6) with time zone not null
);
create index ix_album_songs_album_id on album_songs (album_id);

-- PLAYBACK: a copy of an album's video without the original's metadata, for viewers who may not have the original.
alter table processing_jobs drop constraint ck_processing_jobs_kind;
alter table processing_jobs add constraint ck_processing_jobs_kind
    check (kind in ('PROCESS', 'IMPORT', 'CLIP', 'PLAYBACK'));
