package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.BulkTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaQuery;
import com.narvalo.photoservice.dto.request.MediaTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaUpdateRequestDto;
import com.narvalo.photoservice.dto.response.BulkTagsResponseDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaPageDto;
import com.narvalo.photoservice.dto.response.MediaSummaryDto;
import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.Tag;
import com.narvalo.photoservice.entity.TakenAtSource;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.mapper.MediaMapper;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.TagRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.security.MediaAccessGuard;
import com.narvalo.photoservice.service.MediaService;
import com.narvalo.photoservice.storage.ObjectStorage;
import com.narvalo.photoservice.storage.ObjectStorage.PresignedUrl;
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
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Collection;
import java.util.HashSet;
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
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("takenAt"), Sort.Order.desc("id"));

    private final MediaRepository mediaRepository;
    private final MediaDerivativeRepository derivativeRepository;
    private final TagRepository tagRepository;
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
        Specification<Media> spec = visibleTo(userId, currentUser.isAdmin()).and(uploaded()).and(filters(query, userId));
        if (StringUtils.hasText(query.cursor())) {
            Cursor cursor = Cursor.decode(query.cursor());
            spec = spec.and(after(cursor.takenAt(), cursor.id()));
        }
        List<Media> rows = mediaRepository.findBy(spec, q -> q.sortBy(NEWEST_FIRST).limit(query.size() + 1).all());
        boolean more = rows.size() > query.size();
        List<Media> page = more ? rows.subList(0, query.size()) : rows;

        Map<UUID, MediaDerivative> thumbs = derivatives(page.stream().map(Media::getId).toList(), DerivativeKind.THUMB);
        List<MediaSummaryDto> items = page.stream()
                .map(m -> MediaMapper.toSummary(m, userId, presign(thumbs.get(m.getId()))))
                .toList();
        Media last = page.isEmpty() ? null : page.getLast();
        return new MediaPageDto(items, more ? new Cursor(last.getTakenAt(), last.getId()).encode() : null);
    }

    @Override
    public MediaDetailDto getMedia(UUID id) {
        guard.requireVisible(id);
        return detail(id);
    }

    @Override
    @Transactional
    public MediaDetailDto updateMedia(UUID id, MediaUpdateRequestDto request) {
        Media media = guard.requireOwner(id);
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
        Media media = guard.requireOwner(id);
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
        List<Media> items = request.mediaIds().stream().map(guard::requireOwner).toList();
        Instant now = now();
        for (Media media : items) {
            media.getTags().removeIf(tag -> remove.contains(tag.getId()));
            media.getTags().addAll(add.values());
            media.setUpdatedAt(now);
        }
        log.info("Bulk tag change on {} items: +{} -{}", items.size(), add.keySet(), remove);
        return new BulkTagsResponseDto(items.size());
    }

    private MediaDetailDto detail(UUID id) {
        Media media = mediaRepository.findWithOwnerAndTagsById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found with ID: " + id));
        Map<DerivativeKind, MediaDerivative> derivatives = derivativeRepository.findByMediaId(id).stream()
                .collect(Collectors.toMap(MediaDerivative::getKind, Function.identity()));
        PresignedUrl original = storage.presignGet(media.getOriginalKey(), media.getOriginalFilename());
        // Videos play from the H.264 copy when one was made, otherwise from the original itself (inline).
        PresignedUrl playback = null;
        if (media.getType() == com.narvalo.photoservice.entity.MediaType.VIDEO
                && media.getStatus() == com.narvalo.photoservice.entity.MediaStatus.READY) {
            playback = derivatives.containsKey(DerivativeKind.PLAYBACK)
                    ? presign(derivatives.get(DerivativeKind.PLAYBACK))
                    : storage.presignGet(media.getOriginalKey(), null);
        }
        return MediaMapper.toDetail(media, currentUser.id(), presign(derivatives.get(DerivativeKind.THUMB)),
                presign(derivatives.get(DerivativeKind.PREVIEW)), original, playback);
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

    private Map<UUID, MediaDerivative> derivatives(List<UUID> ids, DerivativeKind kind) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return derivativeRepository.findByMediaIdIn(ids).stream()
                .filter(d -> d.getKind() == kind)
                .collect(Collectors.toMap(MediaDerivative::getMediaId, Function.identity()));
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
