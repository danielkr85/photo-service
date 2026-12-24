package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.processing.PerceptualHash;
import com.narvalo.photoservice.repository.PhotoHash;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SimilarPhotoServiceImplTest {

    @Test
    void bucketedGrouping_findsExactlyWhatComparingEveryPairFinds() {
        Random random = new Random(42);
        List<PhotoHash> photos = new ArrayList<>();
        // Clusters of near-copies (a few bits flipped) among unrelated photos, some with another shape.
        for (int c = 0; c < 40; c++) {
            long base = random.nextLong();
            for (int k = 0; k < 1 + random.nextInt(4); k++) {
                long hash = base;
                for (int flip = random.nextInt(12); flip > 0; flip--) {
                    hash ^= 1L << random.nextInt(64);
                }
                photos.add(new PhotoHash(UUID.randomUUID(), hash, 4000, random.nextInt(5) == 0 ? 4000 : 3000));
            }
        }
        for (int i = 0; i < 300; i++) {
            photos.add(new PhotoHash(UUID.randomUUID(), random.nextLong(), 4000, 3000));
        }

        for (int distance = 0; distance <= SimilarPhotoServiceImpl.MAX_DISTANCE; distance++) {
            assertThat(asSets(SimilarPhotoServiceImpl.group(photos, distance, Map.of())))
                    .as("distance %d", distance)
                    .isEqualTo(asSets(everyPair(photos, distance)));
        }
        assertThat(SimilarPhotoServiceImpl.group(photos, 10, Map.of())).isNotEmpty();
    }

    @Test
    void dismissedPairs_areNotAlikeButStillGroupWithOthers() {
        PhotoHash a = new PhotoHash(UUID.randomUUID(), 0b0000L, 4000, 3000);
        PhotoHash b = new PhotoHash(UUID.randomUUID(), 0b0001L, 4000, 3000);
        PhotoHash c = new PhotoHash(UUID.randomUUID(), 0b0011L, 4000, 3000);
        Map<UUID, Set<Long>> together = Map.of(a.id(), Set.of(1L), b.id(), Set.of(1L, 2L));

        assertThat(SimilarPhotoServiceImpl.group(List.of(a, b), 4, together)).isEmpty();
        assertThat(SimilarPhotoServiceImpl.group(List.of(a, b), 4, Map.of(a.id(), Set.of(1L), b.id(), Set.of(2L))))
                .containsExactly(List.of(a.id(), b.id()));
        // A copy that turned up later is a new suggestion.
        assertThat(SimilarPhotoServiceImpl.group(List.of(a, b, c), 4, together))
                .containsExactly(List.of(a.id(), b.id(), c.id()));
    }

    /** The straightforward version: compare every pair, union what matches. */
    private static List<List<UUID>> everyPair(List<PhotoHash> photos, int distance) {
        int n = photos.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) {
            parent[i] = i;
        }
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                PhotoHash a = photos.get(i);
                PhotoHash b = photos.get(j);
                double ra = (double) a.width() / a.height();
                double rb = (double) b.width() / b.height();
                if (PerceptualHash.distance(a.dhash(), b.dhash()) <= distance
                        && Math.abs(ra - rb) <= 0.03 * Math.max(ra, rb)) {
                    parent[find(parent, Math.max(i, j))] = find(parent, Math.min(i, j));
                }
            }
        }
        java.util.Map<Integer, List<UUID>> groups = new java.util.LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            groups.computeIfAbsent(find(parent, i), k -> new ArrayList<>()).add(photos.get(i).id());
        }
        return groups.values().stream().filter(g -> g.size() > 1).toList();
    }

    private static int find(int[] parent, int i) {
        while (parent[i] != i) {
            i = parent[i];
        }
        return i;
    }

    private static Set<Set<UUID>> asSets(List<List<UUID>> groups) {
        Set<Set<UUID>> sets = new HashSet<>();
        groups.forEach(g -> sets.add(new HashSet<>(g)));
        return sets;
    }
}
