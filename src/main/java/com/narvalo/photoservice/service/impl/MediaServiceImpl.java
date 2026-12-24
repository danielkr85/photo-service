package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.BulkTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaQuery;
import com.narvalo.photoservice.dto.request.MediaTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaUpdateRequestDto;
import com.narvalo.photoservice.dto.response.BulkTagsResponseDto;
import com.narvalo.photoservice.dto.response.MediaDayDto;
import com.narvalo.photoservice.dto.response.MediaDaysPageDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaFacetsDto;
import com.narvalo.photoservice.dto.response.MediaPageDto;
import com.narvalo.photoservice.dto.response.MediaSummaryDto;
import com.narvalo.photoservice.dto.response.TimelineMonthDto;
import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.MediaStatus;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.entity.Tag;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.exception.LockedException;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.mapper.MediaMapper;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.MediaStatistics;
import com.narvalo.photoservice.repository.TagRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.security.MediaAccessGuard;
import com.narvalo.photoservice.service.MediaService;
import com.narvalo.photoservice.storage.ObjectStorage.PresignedUrl;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.narvalo.photoservice.repository.MediaSpecifications.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MediaServiceImpl implements MediaService {

    static final int MAX_PAGE_SIZE = 100;
    static final int MAX_DAYS = 60;
    static final int MAX_SAMPLE = 50;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("takenAt"), Sort.Order.desc("id"));

    private final MediaRepository mediaRepository;
    private final MediaDerivativeRepository derivativeRepository;
    private final MediaStatistics statistics;
    private final TagRepository tagRepository;
    private final UserRepository userRepository;
    private final MediaAccessGuard guard;
    private final ObjectStorage storage;
    private final CurrentUser currentUser;
    private final ProcessingProperties processingProperties;
    private final Clock clock;

    @Override
    public MediaPageDto listMedia(MediaQuery query) {
        if (query.size() < 1 || query.size() > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        long userId = currentUser.id();
        Specification<Media> spec = listed(query);
        if (StringUtils.hasText(query.cursor())) {
            Cursor cursor = Cursor.decode(query.cursor());
            spec = spec.and(after(cursor.takenAt(), cursor.id()));
        }
        List<Media> rows = mediaRepository.findBy(spec, q -> q.sortBy(NEWEST_FIRST).limit(query.size() + 1).all());
        boolean more = rows.size() > query.size();
        List<Media> page = more ? rows.subList(0, query.size()) : rows;

        Media last = page.isEmpty() ? null : page.getLast();
        return new MediaPageDto(summarize(page, userId),
                more ? new Cursor(last.getTakenAt(), last.getId()).encode() : null);
    }

    @Override
    public MediaDaysPageDto listDays(MediaQuery query, int days, int sample) {
        if (days < 1 || days > MAX_DAYS || sample < 1 || sample > MAX_SAMPLE) {
            throw new IllegalArgumentException("days must be between 1 and " + MAX_DAYS + " and sample between 1 and "
                    + MAX_SAMPLE);
        }
        long userId = currentUser.id();
        ZoneId zone = processingProperties.defaultZone();
        Specification<Media> spec = listed(query);
        Specification<Media> older = spec;
        if (StringUtils.hasText(query.cursor())) {
            older = spec.and(takenBefore(dayCursor(query.cursor()).atStartOfDay(zone).toInstant()));
        }
        List<MediaStatistics.DayCount> counts = statistics.countByDay(older, zone, days + 1);
        boolean more = counts.size() > days;
        List<MediaStatistics.DayCount> page = more ? counts.subList(0, days) : counts;

        Map<LocalDate, List<Media>> samples = new LinkedHashMap<>();
        for (MediaStatistics.DayCount day : page) {
            Specification<Media> onDay = spec.and(takenFrom(day.day().atStartOfDay(zone).toInstant()))
                    .and(takenBefore(day.day().plusDays(1).atStartOfDay(zone).toInstant()));
            List<Media> items = day.count() <= sample
                    ? mediaRepository.findBy(onDay, q -> q.sortBy(NEWEST_FIRST).limit(sample).all())
                    : statistics.sample(onDay, sample);
            samples.put(day.day(), items.stream()
                    .sorted(Comparator.comparing(Media::getTakenAt).thenComparing(Media::getId).reversed())
                    .toList());
        }
        Map<UUID, MediaSummaryDto> summaries = summarize(samples.values().stream().flatMap(List::stream).toList(),
                userId).stream().collect(Collectors.toMap(MediaSummaryDto::id, Function.identity()));
        List<MediaDayDto> result = page.stream()
                .map(day -> new MediaDayDto(day.day(), day.count(),
                        samples.get(day.day()).stream().map(m -> summaries.get(m.getId())).toList()))
                .toList();
        return new MediaDaysPageDto(result, more ? page.getLast().day().toString() : null);
    }

    @Override
    public List<MediaSummaryDto> summaries(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        if (ids.size() > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("At most " + MAX_PAGE_SIZE + " ids at a time");
        }
        Set<UUID> wanted = Set.copyOf(ids);
        List<Media> media = mediaRepository.findAll(visibleTo(currentUser.id(), currentUser.isAdmin())
                .and(uploaded())
                .and((root, q, cb) -> root.get("id").in(wanted)));
        return summarize(media, currentUser.id());
    }

    @Override
    public List<UUID> ownIds(MediaQuery query) {
        return statistics.ids(listed(query).and(ownedBy(currentUser.id())));
    }

    /**
     * Summaries with presigned thumbnail (and video hover-clip) URLs, in the order given; one query for all their
     * derivatives. Sensitive items the caller hasn't unlocked get no URLs and no title.
     */
    private List<MediaSummaryDto> summarize(List<Media> media, long userId) {
        Map<UUID, Map<DerivativeKind, MediaDerivative>> files = media.isEmpty() ? Map.of()
                : derivativeRepository.findByMediaIdInAndKindIn(media.stream().map(Media::getId).toList(),
                        List.of(DerivativeKind.THUMB, DerivativeKind.CLIP)).stream()
                        .collect(Collectors.groupingBy(MediaDerivative::getMediaId,
                                Collectors.toMap(MediaDerivative::getKind, Function.identity())));
        boolean unlocked = currentUser.unlocked();
        return media.stream()
                .map(m -> {
                    if (m.isSensitive() && !unlocked) {
                        return MediaMapper.toSummary(m, userId, true, null, null, processingProperties.trashRetention());
                    }
                    Map<DerivativeKind, MediaDerivative> own = files.getOrDefault(m.getId(), Map.of());
                    return MediaMapper.toSummary(m, userId, false, presign(own.get(DerivativeKind.THUMB)),
                            presign(own.get(DerivativeKind.CLIP)), processingProperties.trashRetention());
                })
                .toList();
    }

    private static LocalDate dayCursor(String cursor) {
        try {
            return LocalDate.parse(cursor);
        } catch (java.time.format.DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid cursor");
        }
    }

    @Override
    public MediaDetailDto getMedia(UUID id) {
        guard.requireVisible(id);
        return detail(id);
    }

    @Override
    @Transactional
    public MediaDetailDto updateMedia(UUID id, MediaUpdateRequestDto request) {
        Media media = requireEditable(id);
        media.setTitle(blankToNull(request.title()));
        media.setDescription(blankToNull(request.description()));
        if (request.takenAt() != null && !request.takenAt().equals(media.getTakenAt())) {
            media.setTakenAt(request.takenAt().truncatedTo(ChronoUnit.MICROS));
            media.setTakenAtSource(TakenAtSource.MANUAL);
        }
        media.setUpdatedAt(now());
        mediaRepository.flush();
        return detail(id);
    }

    @Override
    @Transactional
    public MediaDetailDto setTags(UUID id, MediaTagsRequestDto request) {
        Media media = requireEditable(id);
        Set<Tag> tags = new HashSet<>(loadTags(request.tagIds()).values());
        media.getTags().retainAll(tags);
        media.getTags().addAll(tags);
        media.setUpdatedAt(now());
        mediaRepository.flush();
        log.info("Media {} tagged {} by owner", id, request.tagIds());
        return detail(id);
    }

    @Override
    @Transactional
    public BulkTagsResponseDto bulkTags(BulkTagsRequestDto request) {
        Set<Long> overlap = new HashSet<>(request.addOrEmpty());
        overlap.retainAll(request.removeOrEmpty());
        if (!overlap.isEmpty()) {
            throw new IllegalArgumentException("A tag can't be both added and removed: " + overlap);
        }
        Map<Long, Tag> add = loadTags(request.addOrEmpty());
        Set<Long> remove = request.removeOrEmpty();
        loadTags(remove); // unknown ids are an error here too
        List<Media> items = request.mediaIds().stream().map(this::requireEditable).toList();
        Instant now = now();
        for (Media media : items) {
            media.getTags().removeIf(tag -> remove.contains(tag.getId()));
            media.getTags().addAll(add.values());
            media.setUpdatedAt(now);
        }
        log.info("Bulk tag change on {} items: +{} -{}", items.size(), add.keySet(), remove);
        return new BulkTagsResponseDto(items.size());
    }

    @Override
    @Transactional
    public int setSensitive(Set<UUID> ids, boolean sensitive) {
        if (sensitive) {
            boolean pinSet = userRepository.findById(currentUser.id()).map(u -> u.getPinHash() != null).orElse(false);
            if (!pinSet) {
                throw new IllegalStateException("Choose a PIN first, or you couldn't open these items again");
            }
        } else if (!currentUser.unlocked()) {
            throw new LockedException("Enter your PIN to unlock sensitive items first");
        }
        List<Media> items = ids.stream().map(this::requireEditable).toList();
        Instant now = now();
        int changed = 0;
        for (Media media : items) {
            if (media.isSensitive() != sensitive) {
                media.setSensitive(sensitive);
                media.setUpdatedAt(now);
                changed++;
            }
        }
        log.info("{} items marked sensitive={} by user {}", changed, sensitive, currentUser.id());
        return changed;
    }

    @Override
    public List<TimelineMonthDto> timeline(MediaQuery query) {
        ZoneId zone = processingProperties.defaultZone();
        // A /media/days cursor: the days before the next month's first day, i.e. from this month's last day on.
        return statistics.countByMonth(listed(query), zone).stream()
                .map(m -> new TimelineMonthDto(m.month().toString(), m.count(),
                        m.month().plusMonths(1).atDay(1).toString()))
                .toList();
    }

    @Override
    public MediaFacetsDto facets() {
        return new MediaFacetsDto(statistics.cameras(
                visibleTo(currentUser.id(), currentUser.isAdmin()).and(uploaded()).and(inTrash(false))));
    }

    @Override
    @Transactional
    public int trash(Set<UUID> ids) {
        List<Media> items = ids.stream().map(guard::requireOwnerOrAdmin).toList();
        Instant now = now();
        int moved = 0;
        for (Media media : items) {
            if (media.getStatus() == MediaStatus.UPLOADING || media.getStatus() == MediaStatus.IMPORTING) {
                throw new IllegalStateException("An item can't be deleted before its file has arrived");
            }
            if (media.getDeletedAt() == null) {
                media.setDeletedAt(now);
                media.setUpdatedAt(now);
                moved++;
            }
        }
        log.info("{} items moved to the trash by user {}", moved, currentUser.id());
        return moved;
    }

    @Override
    @Transactional
    public int restore(Set<UUID> ids) {
        List<Media> items = ids.stream().map(guard::requireOwnerOrAdmin).toList();
        Instant now = now();
        int restored = 0;
        for (Media media : items) {
            if (media.getDeletedAt() != null) {
                media.setDeletedAt(null);
                media.setUpdatedAt(now);
                restored++;
            }
        }
        log.info("{} items restored from the trash by user {}", restored, currentUser.id());
        return restored;
    }

    @Override
    @Transactional
    public MediaDetailDto transferOwnership(UUID id, Long ownerId) {
        Media media = guard.requireVisible(id);
        if (media.getStatus() == MediaStatus.UPLOADING) {
            throw new IllegalStateException("This item is still being uploaded");
        }
        User owner = userRepository.findById(ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + ownerId));
        log.info("Media {} transferred from user {} to {} by admin {}", id, media.getOwner().getId(), ownerId,
                currentUser.id());
        media.setOwner(owner);
        media.setUpdatedAt(now());
        mediaRepository.flush();
        return detail(id);
    }

    /** Owner only, and not in the trash. */
    private Media requireEditable(UUID id) {
        Media media = guard.requireOwner(id);
        if (media.getDeletedAt() != null) {
            throw new IllegalStateException("This item is in the trash; restore it first");
        }
        return media;
    }

    /** Everything a listing with these filters may contain: the access rule plus the filters. */
    private Specification<Media> listed(MediaQuery query) {
        long userId = currentUser.id();
        return visibleTo(userId, currentUser.isAdmin()).and(uploaded()).and(inTrash(query.trash()))
                .and(filters(query, userId));
    }

    /** The one place that hands out an item's details and files, so the lock on sensitive items is checked here. */
    private MediaDetailDto detail(UUID id) {
        Media media = mediaRepository.findWithOwnerAndTagsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found with ID: " + id));
        if (media.isSensitive() && !currentUser.unlocked()) {
            throw new LockedException("This item is sensitive. Enter your PIN to see it");
        }
        Map<DerivativeKind, MediaDerivative> derivatives = derivativeRepository.findByMediaId(id).stream()
                .collect(Collectors.toMap(MediaDerivative::getKind, Function.identity()));
        PresignedUrl original = storage.presignGet(media.getOriginalKey(), media.getOriginalFilename());
        // Videos play from the H.264 copy when one was made, otherwise from the original itself (inline).
        PresignedUrl playback = null;
        if (media.getType() == MediaType.VIDEO
                && media.getStatus() == MediaStatus.READY) {
            playback = derivatives.containsKey(DerivativeKind.PLAYBACK)
                    ? presign(derivatives.get(DerivativeKind.PLAYBACK))
                    : storage.presignGet(media.getOriginalKey(), null);
        }
        return MediaMapper.toDetail(media, currentUser.id(), currentUser.isAdmin(),
                processingProperties.trashRetention(), presign(derivatives.get(DerivativeKind.THUMB)), presign(derivatives.get(DerivativeKind.PREVIEW)), original, playback);
    }

    private Specification<Media> filters(MediaQuery query, long userId) {
        Specification<Media> spec = Specification.unrestricted();
        if (query.type() != null) {
            spec = spec.and(ofType(query.type()));
        }
        ZoneId zone = processingProperties.defaultZone();
        if (query.from() != null) {
            spec = spec.and(takenFrom(query.from().atStartOfDay(zone).toInstant()));
        }
        if (query.to() != null) {
            spec = spec.and(takenBefore(query.to().plusDays(1).atStartOfDay(zone).toInstant()));
        }
        if (query.tagIds() != null && !query.tagIds().isEmpty()) {
            String mode = query.tagMode() == null ? "any" : query.tagMode();
            spec = spec.and(switch (mode) {
                case "any" -> hasAnyTag(query.tagIds());
                case "all" -> hasAllTags(query.tagIds());
                default -> throw new IllegalArgumentException("tagMode must be 'any' or 'all'");
            });
        }
        if (query.untagged()) {
            spec = spec.and(untagged());
        }
        if (StringUtils.hasText(query.owner())) {
            spec = spec.and(switch (query.owner()) {
                case "me" -> ownedBy(userId);
                case "others" -> notOwnedBy(userId);
                default -> ownedBy(parseOwnerId(query.owner()));
            });
        }
        if (StringUtils.hasText(query.q())) {
            spec = spec.and(matches(query.q()));
            if (!currentUser.unlocked()) {
                spec = spec.and(sensitive(false)); // a match would tell what a locked item is called
            }
        }
        if (StringUtils.hasText(query.camera())) {
            spec = spec.and(takenWith(query.camera()));
        }
        if (query.hasLocation()) {
            spec = spec.and(hasLocation());
        }
        if (query.sensitive()) {
            spec = spec.and(sensitive(true));
        }
        return spec;
    }

    private Map<Long, Tag> loadTags(Collection<Long> ids) {
        Map<Long, Tag> tags = tagRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Tag::getId, Function.identity()));
        for (Long id : ids) {
            if (!tags.containsKey(id)) {
                throw new ResourceNotFoundException("Tag not found with ID: " + id);
            }
        }
        return tags;
    }

    private PresignedUrl presign(MediaDerivative derivative) {
        return derivative != null ? storage.presignGet(derivative.getS3Key(), null) : null;
    }

    private static long parseOwnerId(String owner) {
        try {
            return Long.parseLong(owner);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("owner must be 'me', 'others' or a user ID");
        }
    }

    private static String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /** Opaque to clients: base64url of "takenAt|id" of the last item on the previous page. */
    record Cursor(Instant takenAt, UUID id) {

        String encode() {
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString((takenAt + "|" + id).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String value) {
            try {
                String[] parts = new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8).split("\\|");
                return new Cursor(Instant.parse(parts[0]), UUID.fromString(parts[1]));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid cursor");
            }
        }
    }
}
