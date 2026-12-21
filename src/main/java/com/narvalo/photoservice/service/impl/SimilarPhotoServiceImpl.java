package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.response.SimilarPhotosDto;
import com.narvalo.photoservice.entity.DerivativeKind;
import com.narvalo.photoservice.entity.Media;
import com.narvalo.photoservice.entity.MediaDerivative;
import com.narvalo.photoservice.processing.PerceptualHash;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.PhotoHash;
import com.narvalo.photoservice.service.SimilarPhotoService;
import com.narvalo.photoservice.storage.ObjectStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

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
    private final ObjectStorage storage;

    @Override
    public SimilarPhotosDto findSimilar(int distance) {
        if (distance < 0 || distance > MAX_DISTANCE) {
            throw new IllegalArgumentException("distance must be between 0 and " + MAX_DISTANCE);
        }
        List<List<UUID>> groups = group(mediaRepository.findPhotoHashes(), distance);
        List<List<UUID>> shown = groups.stream().limit(MAX_GROUPS)
                .map(g -> g.size() > MAX_PHOTOS_PER_GROUP ? g.subList(0, MAX_PHOTOS_PER_GROUP) : g)
                .toList();
        List<UUID> ids = shown.stream().flatMap(List::stream).toList();
        if (ids.isEmpty()) {
            return new SimilarPhotosDto(0, List.of());
        }
        Map<UUID, Media> media = mediaRepository.findWithOwnerByIdIn(ids).stream()
                .collect(Collectors.toMap(Media::getId, Function.identity()));
        Map<UUID, String> thumbs = derivativeRepository.findByMediaIdIn(ids).stream()
                .filter(d -> d.getKind() == DerivativeKind.THUMB)
                .collect(Collectors.toMap(MediaDerivative::getMediaId,
                        d -> storage.presignGet(d.getS3Key(), null).url()));
        Comparator<Media> bestFirst = Comparator.comparingLong(SimilarPhotoServiceImpl::pixels)
                .thenComparingLong(Media::getSizeBytes).reversed();
        return new SimilarPhotosDto(groups.size(), shown.stream()
                .map(group -> new SimilarPhotosDto.Group(group.stream().map(media::get).sorted(bestFirst)
                        .map(m -> toDto(m, thumbs.get(m.getId())))
                        .toList()))
                .toList());
    }

    /**
     * Connected groups of two or more photos, in library order. Compares every pair in memory, which is cheap (one
     * XOR and bit count per pair).
     */
    static List<List<UUID>> group(List<PhotoHash> photos, int distance) {
        int n = photos.size();
        long[] hashes = photos.stream().mapToLong(PhotoHash::dhash).toArray();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                if (PerceptualHash.distance(hashes[i], hashes[j]) <= distance
                        && sameShape(photos.get(i), photos.get(j))) {
                    int a = root(parent, i);
                    int b = root(parent, j);
                    parent[Math.max(a, b)] = Math.min(a, b);
                }
            }
        }
        Map<Integer, List<UUID>> groups = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            groups.computeIfAbsent(root(parent, i), key -> new ArrayList<>()).add(photos.get(i).id());
        }
        return groups.values().stream().filter(g -> g.size() > 1).toList();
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

    private static SimilarPhotosDto.Photo toDto(Media m, String thumbUrl) {
        return new SimilarPhotosDto.Photo(m.getId(), m.getOriginalFilename(), m.getTitle(), m.getSizeBytes(),
                m.getMimeType(), m.getWidth(), m.getHeight(), m.getTakenAt(), m.getOwner().getId(),
                m.getOwner().getDisplayName(), thumbUrl);
    }
}
