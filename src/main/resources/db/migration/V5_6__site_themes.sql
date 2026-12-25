-- The site's look: each user's own choice, and the one an album brings along while it is open.
-- Numbered 5.6 because V6 is taken by the people-grouping branch.

-- Both null until the user chooses; "auto" follows the device. Palettes are names only the client knows.
alter table users add column theme_palette varchar(40);
alter table users add column theme_brightness varchar(5);
alter table users add constraint ck_users_theme check (
    (theme_palette is null) = (theme_brightness is null)
    and (theme_brightness is null or theme_brightness in ('light', 'dark', 'auto')));

-- Null: whatever the person looking at the album uses.
alter table albums add column site_palette varchar(40);
alter table albums add column site_brightness varchar(5);
alter table albums add constraint ck_albums_site_brightness check (
    site_brightness is null or site_brightness in ('light', 'dark'));
