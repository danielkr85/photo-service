package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.album.AlbumElementDto;
import com.narvalo.photoservice.dto.album.AlbumMusicDto;
import com.narvalo.photoservice.dto.album.AlbumPageDto;
import com.narvalo.photoservice.dto.album.AlbumSiteThemeDto;
import com.narvalo.photoservice.dto.request.AlbumCreateRequestDto;
import com.narvalo.photoservice.dto.request.AlbumGuestRequestDto;
import com.narvalo.photoservice.dto.request.AlbumOpenItemsRequestDto;
import com.narvalo.photoservice.dto.request.AlbumSharingRequestDto;
import com.narvalo.photoservice.dto.request.AlbumSongRequestDto;
import com.narvalo.photoservice.dto.request.AlbumUpdateRequestDto;
import com.narvalo.photoservice.dto.request.UploadCompleteRequestDto;
import com.narvalo.photoservice.dto.response.AlbumDto;
import com.narvalo.photoservice.dto.response.AlbumGuestDto;
import com.narvalo.photoservice.dto.response.AlbumSharingOptionsDto;
import com.narvalo.photoservice.dto.response.AlbumSharingOptionsDto.Option;
import com.narvalo.photoservice.dto.response.AlbumSongUploadDto;
import com.narvalo.photoservice.dto.response.AlbumSummaryDto;
import com.narvalo.photoservice.dto.response.SignInLinkDto;
import com.narvalo.photoservice.dto.response.UploadResponseDto;
import com.narvalo.photoservice.entity.Album;
import com.narvalo.photoservice.entity.AlbumSong;
import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.MusicKind;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserGroup;
import com.narvalo.photoservice.exception.DuplicateResourceException;
import com.narvalo.photoservice.exception.ForbiddenException;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.processing.JobService;
import com.narvalo.photoservice.repository.AlbumRepository;
import com.narvalo.photoservice.repository.AlbumSongRepository;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.service.AlbumService;
import com.narvalo.photoservice.service.UserService;
import com.narvalo.photoservice.storage.ObjectStorage;
import com.narvalo.photoservice.storage.ObjectStorage.PresignedUrl;
import com.narvalo.photoservice.usage.UsageMeter;
import com.narvalo.photoservice.usage.UsageMetric;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.narvalo.photoservice.repository.MediaSpecifications.inTrash;
import static com.narvalo.photoservice.repository.MediaSpecifications.visibleTo;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AlbumServiceImpl implements AlbumService {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_SONGS = 20;
    /** How many of an album's first items are considered for its cover. */
    private static final int COVER_CANDIDATES = 12;
    private static final Map<String, String> SONG_TYPES = Map.of("mp3", "audio/mpeg", "m4a", "audio/mp4");
    private static final Comparator<Option> BY_NAME = Comparator.comparing(Option::name,
            String.CASE_INSENSITIVE_ORDER).thenComparing(Option::id);

    private final AlbumRepository albumRepository;
    private final AlbumSongRepository songRepository;
    private final MediaRepository mediaRepository;
    private final MediaDerivativeRepository derivativeRepository;
    private final GroupRepository groupRepository;
    private final UserRepository userRepository;
    private final UserService userService;
    private final JobService jobService;
    private final ObjectStorage storage;
    private final UsageMeter usageMeter;
    private final CurrentUser currentUser;
    private final Clock clock;

    @Override
    public List<AlbumSummaryDto> listAlbums() {
        List<Album> albums = albumRepository.findVisible(currentUser.id(), currentUser.isAdmin());
        Map<UUID, List<AlbumPageDto>> pages = new HashMap<>();
        Map<UUID, List<UUID>> candidates = new HashMap<>();
        for (Album album : albums) {
            List<AlbumPageDto> own = readPages(album.getPages());
            pages.put(album.getId(), own);
            candidates.put(album.getId(), mediaIds(own).stream().limit(COVER_CANDIDATES).toList());
        }
        Set<UUID> wanted = candidates.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        Map<UUID, Media> media = shown(wanted);
        Set<UUID> visible = visibleAnyway(media.keySet());
        Map<UUID, Map<DerivativeKind, MediaDerivative>> files = derivatives(media.keySet(),
                List.of(DerivativeKind.THUMB));
        boolean unlocked = currentUser.unlocked();
        return albums.stream().map(album -> {
            String cover = candidates.get(album.getId()).stream()
                    .map(media::get)
                    .filter(Objects::nonNull)
                    .filter(m -> opened(album, m) || visible.contains(m.getId()))
                    .filter(m -> !m.isSensitive() || unlocked)
                    .map(m -> url(files.getOrDefault(m.getId(), Map.of()).get(DerivativeKind.THUMB)))
                    .filter(Objects::nonNull)
                    .findFirst().orElse(null);
            List<AlbumPageDto> own = pages.get(album.getId());
            return new AlbumSummaryDto(album.getId(), album.getTitle(), album.getDescription(), album.getTheme(),
                    album.getOwner().getDisplayName(), mine(album), canEdit(album),
                    !album.getGroups().isEmpty() || !album.getUsers().isEmpty(), own.size(),
                    own.getFirst().background().color(), cover, album.getUpdatedAt());
        }).toList();
    }

    @Override
    public AlbumDto getAlbum(UUID id) {
        return toDto(requireVisible(id));
    }

    @Override
    @Transactional
    public AlbumDto createAlbum(AlbumCreateRequestDto request) {
        if (!currentUser.isMember()) {
            throw new ForbiddenException("Your account can't create albums");
        }
        checkElements(request.pages());
        Set<UUID> media = mediaIds(request.pages());
        requireAddable(media);
        Album album = Album.builder()
                .id(UUID.randomUUID())
                .owner(userRepository.getReferenceById(currentUser.id()))
                .title(request.title().strip())
                .theme(request.theme())
                .pages(JSON.writeValueAsString(request.pages()))
                .createdAt(now())
                .build();
        album.getMediaIds().addAll(media);
        albumRepository.saveAndFlush(album);
        jobService.queueMissingAlbumCopies();
        log.info("Album {} created by user {}", album.getId(), currentUser.id());
        return toDto(album);
    }

    @Override
    @Transactional
    public AlbumDto updateAlbum(UUID id, AlbumUpdateRequestDto request) {
        Album album = requireEditable(id);
        if (request.version() != album.getVersion()) {
            throw new DuplicateResourceException(
                    "This album was changed somewhere else in the meantime. Reload it to continue");
        }
        checkElements(request.pages());
        if (request.music().kind() == MusicKind.TUNE && request.music().tune() == null) {
            throw new IllegalArgumentException("Choose a tune");
        }

        // Items already on the pages may stay even if the caller can't see them (any more), so that saving never
        // fails because of them. Those removed for good meanwhile are dropped.
        Set<UUID> known = mediaIds(readPages(album.getPages()));
        Set<UUID> wanted = mediaIds(request.pages());
        Set<UUID> added = new HashSet<>(wanted);
        added.removeAll(known);
        requireAddable(added);
        Set<UUID> kept = new HashSet<>(wanted);
        kept.retainAll(known);
        Set<UUID> placed = kept.isEmpty() ? new HashSet<>() : mediaRepository.findAllById(kept).stream()
                .map(Media::getId).collect(Collectors.toCollection(HashSet::new));
        placed.addAll(added);

        album.setTitle(request.title().strip());
        album.setDescription(StringUtils.hasText(request.description()) ? request.description().strip() : null);
        album.setTheme(request.theme());
        album.setSitePalette(request.siteTheme().palette());
        album.setSiteBrightness(request.siteTheme().brightness());
        album.setPages(JSON.writeValueAsString(only(request.pages(), placed)));
        album.setMusicKind(request.music().kind());
        album.setMusicTune(request.music().kind() == MusicKind.TUNE ? request.music().tune() : null);
        album.getMediaIds().retainAll(placed);
        album.getMediaIds().addAll(placed);
        album.getOpenedIds().retainAll(placed); // placed again later, it has to be opened again
        album.setVersion(album.getVersion() + 1);
        album.setUpdatedAt(now());
        albumRepository.flush();
        if (!added.isEmpty()) {
            jobService.queueMissingAlbumCopies();
        }
        return toDto(album);
    }

    @Override
    @Transactional
    public void deleteAlbum(UUID id) {
        Album album = requireEditable(id);
        // Files first: if storage fails, the album stays and can be deleted again.
        List<AlbumSong> songs = songRepository.findByAlbumIdOrderByCreatedAtAscIdAsc(id);
        songs.forEach(this::deleteFile);
        songRepository.deleteAll(songs);
        songRepository.flush();
        albumRepository.delete(album);
        log.info("Album {} deleted by user {}", id, currentUser.id());
    }

    @Override
    public AlbumSharingOptionsDto sharingOptions() {
        long me = currentUser.id();
        return new AlbumSharingOptionsDto(
                groupRepository.findAll().stream().map(AlbumServiceImpl::option).sorted(BY_NAME).toList(),
                userRepository.findAll().stream().filter(u -> u.isEnabled() && u.getId() != me)
                        .map(AlbumServiceImpl::option).sorted(BY_NAME).toList());
    }

    @Override
    @Transactional
    public AlbumDto setSharing(UUID id, AlbumSharingRequestDto request) {
        Album album = requireEditable(id);
        List<UserGroup> groups = groupRepository.findAllById(request.groupIds());
        requireAll("Group", request.groupIds(), groups.stream().map(UserGroup::getId).toList());
        List<User> users = userRepository.findAllById(request.userIds());
        requireAll("User", request.userIds(), users.stream().map(User::getId).toList());
        album.getGroups().retainAll(new HashSet<>(groups));
        album.getGroups().addAll(groups);
        album.getUsers().retainAll(new HashSet<>(users));
        album.getUsers().addAll(users);
        albumRepository.flush();
        log.info("Album {} shared with groups {} and users {} by user {}", id, request.groupIds(),
                request.userIds(), currentUser.id());
        return toDto(album);
    }

    @Override
    @Transactional
    public AlbumGuestDto addGuest(UUID id, AlbumGuestRequestDto request) {
        Album album = requireEditable(id);
        SignInLinkDto link = userService.createGuest(request.displayName());
        album.getUsers().add(userRepository.getReferenceById(link.userId()));
        albumRepository.flush();
        log.info("Album {} shared with new user {} by admin {}", id, link.userId(), currentUser.id());
        return new AlbumGuestDto(toDto(album), link);
    }

    @Override
    @Transactional
    public AlbumDto openItems(UUID id, AlbumOpenItemsRequestDto request) {
        Album album = requireEditable(id);
        Set<UUID> missing = new TreeSet<>(request.mediaIds());
        missing.removeAll(album.getMediaIds());
        if (!missing.isEmpty()) {
            throw new ResourceNotFoundException("Not in this album: media with ID " + missing.iterator().next());
        }
        if (request.opened()) {
            album.getOpenedIds().addAll(request.mediaIds());
        } else {
            album.getOpenedIds().removeAll(request.mediaIds());
        }
        albumRepository.flush();
        log.info("Album {}: items {} {} by admin {}", id, request.mediaIds(),
                request.opened() ? "opened" : "closed", currentUser.id());
        return toDto(album);
    }

    @Override
    @Transactional
    public AlbumSongUploadDto startSong(UUID id, AlbumSongRequestDto request) {
        requireEditable(id);
        String filename = request.filename().strip();
        String extension = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String mimeType = SONG_TYPES.get(extension);
        if (mimeType == null) {
            throw new IllegalArgumentException("Songs must be MP3 or M4A files");
        }
        if (songRepository.findByAlbumIdOrderByCreatedAtAscIdAsc(id).size() >= MAX_SONGS) {
            throw new IllegalArgumentException("An album can have at most " + MAX_SONGS + " songs");
        }
        UUID songId = UUID.randomUUID();
        String key = "albums/" + id + "/" + songId + "." + extension;
        String uploadId = storage.createMultipartUpload(key, mimeType);
        songRepository.save(AlbumSong.builder().id(songId).albumId(id).filename(filename).s3Key(key)
                .mimeType(mimeType).sizeBytes(request.size()).uploadId(uploadId).createdAt(now()).build());
        List<UploadResponseDto.PartUrl> parts = new ArrayList<>();
        for (int part = 1; part <= partCount(request.size()); part++) {
            parts.add(new UploadResponseDto.PartUrl(part, storage.presignUploadPart(key, uploadId, part)));
        }
        return new AlbumSongUploadDto(songId, UploadServiceImpl.PART_SIZE, parts, storage.uploadUrlsExpireAt());
    }

    @Override
    @Transactional
    public AlbumDto completeSong(UUID id, UUID songId, UploadCompleteRequestDto request) {
        Album album = requireEditable(id);
        AlbumSong song = requireSong(id, songId);
        if (song.getUploadId() == null) {
            throw new IllegalStateException("This upload is already complete");
        }
        storage.completeMultipartUpload(song.getS3Key(), song.getUploadId(), request.parts().stream()
                .map(p -> new ObjectStorage.CompletedPart(p.partNumber(), p.etag())).toList());
        long stored = storage.size(song.getS3Key());
        usageMeter.record(UsageMetric.BROWSER_UPLOAD, request.parts().size(), stored);
        if (stored != song.getSizeBytes()) {
            storage.delete(song.getS3Key()); // the row goes with the abandoned uploads
            throw new IllegalArgumentException("The uploaded file is " + stored + " bytes, expected "
                    + song.getSizeBytes() + "; please upload it again");
        }
        song.setUploadId(null);
        songRepository.flush();
        log.info("Song {} added to album {} by user {}", songId, id, currentUser.id());
        return toDto(album);
    }

    @Override
    @Transactional
    public AlbumDto deleteSong(UUID id, UUID songId) {
        Album album = requireEditable(id);
        AlbumSong song = requireSong(id, songId);
        deleteFile(song);
        songRepository.delete(song);
        songRepository.flush();
        return toDto(album);
    }

    @Override
    @Transactional
    public int cleanupStaleSongs() {
        List<AlbumSong> stale = songRepository.findByUploadIdIsNotNullAndCreatedAtBefore(
                now().minus(UploadServiceImpl.STALE_AFTER));
        stale.forEach(this::deleteFile);
        songRepository.deleteAll(stale);
        return stale.size();
    }

    // ---- Access ----

    private Album requireVisible(UUID id) {
        return albumRepository.findVisibleById(id, currentUser.id(), currentUser.isAdmin())
                .orElseThrow(() -> notFound(id));
    }

    /** Locks the album for the change; 404 if the caller can't see it, 403 if they can only look at it. */
    private Album requireEditable(UUID id) {
        // Lock before anything else reads the album: a lock taken later would keep the state read before waiting.
        Album album = albumRepository.lockById(id).orElseThrow(() -> notFound(id));
        requireVisible(id);
        if (!canEdit(album)) {
            throw new ForbiddenException("Only the album's owner or an admin can change it");
        }
        return album;
    }

    private boolean mine(Album album) {
        return album.getOwner().getId().equals(currentUser.id());
    }

    private boolean canEdit(Album album) {
        return currentUser.isAdmin() || (mine(album) && currentUser.isMember());
    }

    /** Whether sharing the album shows this item to people: its owner's own items, and others only if an admin said so. */
    private static boolean opened(Album album, Media media) {
        return ownersOwn(album, media) || album.getOpenedIds().contains(media.getId());
    }

    private static boolean ownersOwn(Album album, Media media) {
        return media.getOwner().getId().equals(album.getOwner().getId());
    }

    /**
     * Items albums can show this caller at all: processed, not in the trash, and not sensitive for someone without a PIN
     * (they could never uncover it). Says nothing about who may see them otherwise.
     */
    private Map<UUID, Media> shown(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Specification<Media> ready = (root, q, cb) -> cb.and(root.get("id").in(ids),
                cb.equal(root.get("status"), MediaStatus.READY));
        boolean pin = currentUser.isMember();
        return mediaRepository.findAll(ready.and(inTrash(false))).stream()
                .filter(m -> pin || !m.isSensitive())
                .collect(Collectors.toMap(Media::getId, Function.identity()));
    }

    /** Those of the items the caller sees in the library too, by the usual rules. */
    private Set<UUID> visibleAnyway(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Set.of();
        }
        Specification<Media> among = (root, q, cb) -> root.get("id").in(ids);
        return mediaRepository.findAll(visibleTo(currentUser.id(), currentUser.isAdmin()).and(among)).stream()
                .map(Media::getId).collect(Collectors.toSet());
    }

    /** Only what the caller sees themselves can be put on a page. */
    private void requireAddable(Set<UUID> ids) {
        Set<UUID> missing = new TreeSet<>(ids);
        missing.removeAll(visibleAnyway(shown(ids).keySet()));
        if (!missing.isEmpty()) {
            throw new ResourceNotFoundException("Media not found with ID: " + missing.iterator().next());
        }
    }

    private AlbumSong requireSong(UUID albumId, UUID songId) {
        return songRepository.findByIdAndAlbumId(songId, albumId)
                .orElseThrow(() -> new ResourceNotFoundException("Song not found with ID: " + songId));
    }

    // ---- Content ----

    private static void checkElements(List<AlbumPageDto> pages) {
        for (AlbumPageDto page : pages) {
            for (AlbumElementDto e : page.elements()) {
                boolean complete = switch (e.kind()) {
                    case MEDIA -> e.mediaId() != null;
                    case STICKER -> e.sticker() != null;
                    case TEXT -> e.text() != null && e.font() != null && e.fontSize() != null && e.color() != null;
                };
                if (!complete) {
                    throw new IllegalArgumentException("Element " + e.id() + " is incomplete for its kind");
                }
                AlbumElementDto.Trim trim = e.trim();
                if (trim != null && trim.endMs() - trim.startMs() < AlbumElementDto.Trim.MIN_LENGTH_MS) {
                    throw new IllegalArgumentException("A part of a video must be at least half a second long");
                }
            }
        }
    }

    /** The photos and videos on the pages, in order. */
    private static Set<UUID> mediaIds(List<AlbumPageDto> pages) {
        return pages.stream().flatMap(p -> p.elements().stream())
                .filter(e -> e.kind() == AlbumElementDto.Kind.MEDIA)
                .map(AlbumElementDto::mediaId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** The pages without elements showing other items than these. */
    private static List<AlbumPageDto> only(List<AlbumPageDto> pages, Set<UUID> media) {
        return pages.stream()
                .map(p -> new AlbumPageDto(p.id(), p.background(), p.transition(), p.elements().stream()
                        .filter(e -> e.kind() != AlbumElementDto.Kind.MEDIA || media.contains(e.mediaId()))
                        .toList()))
                .toList();
    }

    private AlbumDto toDto(Album album) {
        boolean editor = canEdit(album);
        List<AlbumPageDto> pages = readPages(album.getPages());
        Map<UUID, Media> media = shown(mediaIds(pages));
        Set<UUID> visible = visibleAnyway(media.keySet());
        Map<UUID, Map<DerivativeKind, MediaDerivative>> files = derivatives(media.keySet(),
                List.of(DerivativeKind.THUMB, DerivativeKind.PREVIEW, DerivativeKind.CLIP, DerivativeKind.PLAYBACK));
        boolean unlocked = currentUser.unlocked();
        List<AlbumDto.Item> items = mediaIds(pages).stream()
                .map(media::get)
                .filter(Objects::nonNull)
                .filter(m -> opened(album, m) || visible.contains(m.getId()))
                .map(m -> toItem(album, m, files.getOrDefault(m.getId(), Map.of()), visible.contains(m.getId()),
                        m.isSensitive() && !unlocked))
                .toList();
        Set<UUID> seen = items.stream().map(AlbumDto.Item::id).collect(Collectors.toSet());
        List<AlbumDto.Song> songs = songRepository.findByAlbumIdOrderByCreatedAtAscIdAsc(album.getId()).stream()
                .filter(s -> s.getUploadId() == null)
                .map(s -> new AlbumDto.Song(s.getId(), s.getFilename(), s.getSizeBytes(),
                        storage.presignGet(s.getS3Key(), null).url()))
                .toList();
        AlbumDto.Sharing sharing = editor ? new AlbumDto.Sharing(
                album.getGroups().stream().map(AlbumServiceImpl::option).sorted(BY_NAME).toList(),
                album.getUsers().stream().map(AlbumServiceImpl::option).sorted(BY_NAME).toList()) : null;
        return new AlbumDto(album.getId(), album.getTitle(), album.getDescription(), album.getTheme(),
                new AlbumSiteThemeDto(album.getSitePalette(), album.getSiteBrightness()),
                album.getOwner().getDisplayName(), mine(album), editor, album.getVersion(),
                editor ? pages : only(pages, seen), items,
                new AlbumMusicDto(album.getMusicKind(), album.getMusicTune()), songs, sharing,
                album.getCreatedAt(), album.getUpdatedAt());
    }

    private AlbumDto.Item toItem(Album album, Media m, Map<DerivativeKind, MediaDerivative> files,
            boolean visibleAnyway, boolean locked) {
        String playback = null;
        if (!locked && m.getType() == MediaType.VIDEO) {
            playback = url(files.get(DerivativeKind.PLAYBACK));
            if (playback == null && visibleAnyway) {
                // Never for people who only have the album: the original can carry its location and camera.
                playback = storage.presignGet(m.getOriginalKey(), null).url();
            }
        }
        return new AlbumDto.Item(m.getId(), m.getType(), m.getWidth(), m.getHeight(), m.getDurationMs(),
                opened(album, m),
                canEdit(album) && !ownersOwn(album, m) ? m.getOwner().getDisplayName() : null,
                m.isSensitive(), locked,
                locked ? null : url(files.get(DerivativeKind.THUMB)),
                locked ? null : url(files.get(DerivativeKind.PREVIEW)),
                locked ? null : url(files.get(DerivativeKind.CLIP)), playback);
    }

    private Map<UUID, Map<DerivativeKind, MediaDerivative>> derivatives(Collection<UUID> ids,
            List<DerivativeKind> kinds) {
        return ids.isEmpty() ? Map.of() : derivativeRepository.findByMediaIdInAndKindIn(ids, kinds).stream()
                .collect(Collectors.groupingBy(MediaDerivative::getMediaId,
                        Collectors.toMap(MediaDerivative::getKind, Function.identity())));
    }

    private String url(MediaDerivative derivative) {
        PresignedUrl url = derivative != null ? storage.presignGet(derivative.getS3Key(), null) : null;
        return url != null ? url.url() : null;
    }

    private void deleteFile(AlbumSong song) {
        if (song.getUploadId() != null) {
            storage.abortMultipartUpload(song.getS3Key(), song.getUploadId());
        }
        storage.delete(song.getS3Key());
    }

    private static List<AlbumPageDto> readPages(String json) {
        return JSON.readValue(json, new TypeReference<List<AlbumPageDto>>() { });
    }

    private static void requireAll(String what, Set<Long> wanted, List<Long> found) {
        Set<Long> missing = new TreeSet<>(wanted);
        found.forEach(missing::remove);
        if (!missing.isEmpty()) {
            throw new ResourceNotFoundException(what + " not found with ID: " + missing.iterator().next());
        }
    }

    private static Option option(UserGroup group) {
        return new Option(group.getId(), group.getName());
    }

    private static Option option(User user) {
        return new Option(user.getId(), user.getDisplayName());
    }

    private static int partCount(long size) {
        return (int) ((size + UploadServiceImpl.PART_SIZE - 1) / UploadServiceImpl.PART_SIZE);
    }

    private static ResourceNotFoundException notFound(UUID id) {
        return new ResourceNotFoundException("Album not found with ID: " + id);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
