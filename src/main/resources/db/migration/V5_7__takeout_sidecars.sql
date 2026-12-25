-- Google Takeout: what its JSON files say about the photos and videos beside them.

-- Only while a scan runs: matched to files as those are recorded, removed when the scan ends.
create table scan_sidecars (
    scan_id     bigint        not null,
    -- Below "Takeout/", lower case: the parts of one export can be unpacked beside each other.
    folder      varchar(2048) not null,
    -- File name without ".json", lower case.
    name        varchar(255)  not null,
    taken_at    timestamp(6) with time zone,
    latitude    double precision,
    longitude   double precision,
    description varchar(4000),
    trashed     boolean       not null,
    locked      boolean       not null,
    constraint fk_scan_sidecars_scan foreign key (scan_id) references scans (id) on delete cascade
);
create index ix_scan_sidecars_name on scan_sidecars (scan_id, name);

alter table scan_items
    add column latitude    double precision,
    add column longitude   double precision,
    add column description varchar(4000),
    add column sensitive   boolean not null default false,
    drop constraint ck_scan_items_classification,
    add constraint ck_scan_items_classification
        check (classification in ('NEW', 'IN_LIBRARY', 'DUPLICATE_IN_SCAN', 'TRASHED', 'UNSUPPORTED', 'ERROR')),
    drop constraint ck_scan_items_taken_at_source,
    add constraint ck_scan_items_taken_at_source
        check (taken_at_source in ('FILE_MTIME', 'MTIME_TAG', 'FOLDER', 'STORED', 'TAKEOUT'));

alter table media
    drop constraint ck_media_taken_at_source,
    add constraint ck_media_taken_at_source
        check (taken_at_source in ('EXIF', 'FILE_MTIME', 'FOLDER', 'TAKEOUT', 'UPLOAD', 'MANUAL'));
