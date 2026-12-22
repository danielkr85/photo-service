-- The capture time a scanned file gets if it has no date of its own, and where that came from (see ScanDateSource).
alter table scan_items
    add column taken_at        timestamp(6) with time zone,
    add column taken_at_source varchar(20),
    add constraint ck_scan_items_taken_at_source
        check (taken_at_source in ('FILE_MTIME', 'MTIME_TAG', 'FOLDER', 'STORED'));

update scan_items i
set taken_at        = i.last_modified,
    taken_at_source = case when s.source = 'S3' then 'STORED' else 'FILE_MTIME' end
from scans s
where s.id = i.scan_id
  and i.last_modified is not null;

-- FOLDER: the day from a year=/month=/day= folder, shown as approximate like FILE_MTIME.
alter table media
    drop constraint ck_media_taken_at_source,
    add constraint ck_media_taken_at_source
        check (taken_at_source in ('EXIF', 'FILE_MTIME', 'FOLDER', 'UPLOAD', 'MANUAL'));
