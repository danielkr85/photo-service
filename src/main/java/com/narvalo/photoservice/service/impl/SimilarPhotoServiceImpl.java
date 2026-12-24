package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.response.SimilarDismissalDto;
import com.narvalo.photoservice.dto.response.SimilarPhotosDto;
import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.entity.SimilarDismissal;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.processing.PerceptualHash;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.repository.DismissedPhoto;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.PhotoHash;
import com.narvalo.photoservice.repository.SimilarDismissalRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.service.SimilarPhotoService;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SimilarPhotoServiceImpl implements SimilarPhotoService {

    static final int MAX_DISTANCE = 10;
    static final int MAX_GROUPS = 100;
    static final int MAX_PHOTOS_PER_GROUP = 50;
    /** Copies keep their shape; allows for rounding when resizing. */
    private static final double SHAPE_TOLERANCE = 0.03;

    private final MediaRepository mediaRepository;
    private final MediaDerivativeRepository derivativeRepository;
    private final SimilarDismissalRepository dismissalRepository;
    private final ObjectStorage storage;
    private final CurrentUser currentUser;
    private final ProcessingProperties processingProperties;
    private final Clock clock;

    @Override
    public SimilarPhotosDto findSimilar(int distance) {
        if (distance < 0 || distance > MAX_DISTANCE) {
            throw new IllegalArgumentException("distance must be between 0 and " + MAX_DISTANCE);
        }
        Map<UUID, Set<Long>> dismissals = dismissalRepository.findDismissedPhotos().stream()
                .collect(Collectors.groupingBy(DismissedPhoto::mediaId,
                        Collectors.mapping(DismissedPhoto::dismissalId, Collectors.toSet())));
        return toDto(group(mediaRepository.findPhotoHashes(), distance, dismissals).stream()
                .map(ids -> new Suggestion(null, ids))
                .toList());
    }

    @Override
    @Transactional
    public SimilarDismissalDto dismiss(Set<UUID> mediaIds) {
        if (mediaRepository.countByIdIn(mediaIds) != mediaIds.size()) {
            throw new ResourceNotFoundException("Some of these photos no longer exist");
        }
        SimilarDismissal dismissal = dismissalRepository.save(SimilarDismissal.builder()
                .mediaIds(mediaIds)
                .createdAt(clock.instant().truncatedTo(ChronoUnit.MICROS))
                .build());
        log.info("Similar photos suggestion {} ({} photos) discarded by user {}", dismissal.getId(), mediaIds.size(),
                currentUser.id());
        return new SimilarDismissalDto(dismissal.getId());
    }

    @Override
    public SimilarPhotosDto findDismissed() {
        Map<Long, List<UUID>> photos = dismissalRepository.findDismissedPhotos().stream()
                .collect(Collectors.groupingBy(DismissedPhoto::dismissalId, LinkedHashMap::new,
                        Collectors.mapping(DismissedPhoto::mediaId, Collectors.toList())));
        return toDto(photos.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(e -> new Suggestion(e.getKey(), e.getValue()))
                .toList());
    }

    @Override
    @Transactional
    public void undismiss(Long dismissalId) {
        SimilarDismissal dismissal = dismissalRepository.findById(dismissalId)
                .orElseThrow(() -> new ResourceNotFoundException("Discarded suggestion not found with ID: " + dismissalId));
        dismissalRepository.delete(dismissal);
        log.info("Similar photos suggestion {} brought back by user {}", dismissalId, currentUser.id());
    }

    /** A group of photos that look alike; {@code dismissalId} is null unless it was discarded. */
    private record Suggestion(Long dismissalId, List<UUID> ids) {

        List<UUID> shown() {
            return ids.size() > MAX_PHOTOS_PER_GROUP ? ids.subList(0, MAX_PHOTOS_PER_GROUP) : ids;
        }
    }

    private SimilarPhotosDto toDto(List<Suggestion> suggestions) {
        List<Suggestion> shown = suggestions.stream().limit(MAX_GROUPS).toList();
        Set<UUID> ids = shown.stream().flatMap(s -> s.shown().stream()).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return new SimilarPhotosDto(0, List.of());
        }
        Map<UUID, Media> media = mediaRepository.findWithOwnerAndTagsByIdIn(ids).stream()
                .collect(Collectors.toMap(Media::getId, Function.identity()));
        Map<UUID, String> thumbs = derivativeRepository.findByMediaIdInAndKind(ids, DerivativeKind.THUMB).stream()
                .collect(Collectors.toMap(MediaDerivative::getMediaId,
                        d -> storage.presignGet(d.getS3Key(), null).url()));
        boolean unlocked = currentUser.unlocked();
        Comparator<Media> bestFirst = Comparator.comparingLong(SimilarPhotoServiceImpl::pixels)
                .thenComparingLong(Media::getSizeBytes).reversed();
        ZoneId zone = processingProperties.defaultZone();
        return new SimilarPhotosDto(suggestions.size(), shown.stream()
                .map(s -> new SimilarPhotosDto.Group(s.dismissalId(), s.ids(),
                        s.shown().stream().map(media::get).sorted(bestFirst)
                                .map(m -> toDto(m, m.isSensitive() && !unlocked, thumbs.get(m.getId()), zone))
                                .toList()))
                .toList());
    }

    /**
     * Connected groups of two or more photos, in library order.
     * <p>
     * Comparing every pair grows with the square of the library. Instead, by the pigeonhole principle, two 64-bit
     * hashes at most {@code distance} bits apart are identical in at least one of {@code distance + 1} slices of
     * the hash. So photos are bucketed by each slice's value and only photos sharing a bucket are compared: the same
     * groups as comparing everything, for a fraction of the work when the distance is small.
     *
     * @param dismissals per photo the discarded suggestions it was in; two photos sharing one don't count as alike
     */
    static List<List<UUID>> group(List<PhotoHash> photos, int distance, Map<UUID, Set<Long>> dismissals) {
        int n = photos.size();
        long[] hashes = photos.stream().mapToLong(PhotoHash::dhash).toArray();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        int slices = Math.min(distance + 1, 64);
        for (int slice = 0; slice < slices; slice++) {
            int from = slice * 64 / slices;
            int bits = (slice + 1) * 64 / slices - from;
            long mask = bits == 64 ? -1L : ((1L << bits) - 1) << from;
            Map<Long, List<Integer>> buckets = new java.util.HashMap<>();
            for (int i = 0; i < n; i++) {
                buckets.computeIfAbsent(hashes[i] & mask, key -> new ArrayList<>()).add(i);
            }
            for (List<Integer> bucket : buckets.values()) {
                for (int x = 0; x < bucket.size(); x++) {
                    for (int y = x + 1; y < bucket.size(); y++) {
                        int i = bucket.get(x);
                        int j = bucket.get(y);
                        if (root(parent, i) != root(parent, j)
                                && PerceptualHash.distance(hashes[i], hashes[j]) <= distance
                                && sameShape(photos.get(i), photos.get(j))
                                && !dismissedTogether(photos.get(i), photos.get(j), dismissals)) {
                            int a = root(parent, i);
                            int b = root(parent, j);
                            parent[Math.max(a, b)] = Math.min(a, b);
                        }
                    }
                }
            }
        }
        Map<Integer, List<UUID>> groups = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            groups.computeIfAbsent(root(parent, i), key -> new ArrayList<>()).add(photos.get(i).id());
        }
        return groups.values().stream().filter(g -> g.size() > 1).toList();
    }

    private static boolean dismissedTogether(PhotoHash a, PhotoHash b, Map<UUID, Set<Long>> dismissals) {
        return !Collections.disjoint(dismissals.getOrDefault(a.id(), Set.of()),
                dismissals.getOrDefault(b.id(), Set.of()));
    }

    private static int root(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    private static boolean sameShape(PhotoHash a, PhotoHash b) {
        if (a.width() == null || a.height() == null || b.width() == null || b.height() == null) {
            return true;
        }
        double ratioA = (double) a.width() / a.height();
        double ratioB = (double) b.width() / b.height();
        return Math.abs(ratioA - ratioB) <= SHAPE_TOLERANCE * Math.max(ratioA, ratioB);
    }

    private static long pixels(Media m) {
        return m.getWidth() != null && m.getHeight() != null ? (long) m.getWidth() * m.getHeight() : 0;
    }

    private static SimilarPhotosDto.Photo toDto(Media m, boolean locked, String thumbUrl, ZoneId zone) {
        List<SimilarPhotosDto.PhotoTag> tags = locked ? List.of() : m.getTags().stream()
                .map(t -> new SimilarPhotosDto.PhotoTag(t.getId(), t.getName()))
                .sorted(Comparator.comparing(SimilarPhotosDto.PhotoTag::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
        return new SimilarPhotosDto.Photo(m.getId(), locked ? null : m.getOriginalFilename(),
                locked ? null : m.getTitle(), m.getSizeBytes(),
                m.getMimeType(), m.getWidth(), m.getHeight(), m.getTakenAt(),
                m.getTakenAt().atZone(zone).toLocalDate(), m.getOwner().getId(),
                m.getOwner().getDisplayName(), tags, locked, locked ? null : thumbUrl);
    }
}
