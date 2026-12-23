-- Hover previews: a short silent clip per video (CLIP derivative), and the job that adds one to a video already
-- in the library.
alter table media_derivatives drop constraint ck_media_derivatives_kind;
alter table media_derivatives add constraint ck_media_derivatives_kind
    check (kind in ('THUMB', 'PREVIEW', 'POSTER', 'PLAYBACK', 'CLIP'));

alter table processing_jobs drop constraint ck_processing_jobs_kind;
alter table processing_jobs add constraint ck_processing_jobs_kind check (kind in ('PROCESS', 'IMPORT', 'CLIP'));
