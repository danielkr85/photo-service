-- Trash (soft delete, purged after a retention period), camera filter and near-duplicate detection.

alter table media add column deleted_at timestamp(6) with time zone;
create index ix_media_deleted_at on media (deleted_at) where deleted_at is not null;

create index ix_media_camera_model on media (camera_model) where camera_model is not null;

-- 64-bit difference hash of a photo's thumbnail; null for videos and for pictures too plain to compare.
alter table media add column dhash bigint;
