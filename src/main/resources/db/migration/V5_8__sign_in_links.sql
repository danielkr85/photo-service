-- Personal sign-in links: an admin sends someone a link that opens an album without a password or Google account.
-- Numbered 5.8 because V6 is taken by the people-grouping branch.

-- People who only ever use their link have no email.
alter table users alter column email drop not null;
alter table users add constraint ck_users_email check (email is not null or role = 'ALBUM_VIEWER');

-- At most one link per person, stored as a SHA-256 hash. Only for ALBUM_VIEWER: whoever has the link is signed in.
alter table users add column link_token_hash varchar(64);
alter table users add column link_expires_at timestamp(6) with time zone;
alter table users add constraint uk_users_link_token_hash unique (link_token_hash);
alter table users add constraint ck_users_link check (
    (link_token_hash is null) = (link_expires_at is null)
    and (link_token_hash is null or role = 'ALBUM_VIEWER'));

-- The link a session was started with; null for passwords and Google. The session is over once that is no longer the
-- user's link (cancelled or replaced).
alter table refresh_tokens add column link_token_hash varchar(64);
