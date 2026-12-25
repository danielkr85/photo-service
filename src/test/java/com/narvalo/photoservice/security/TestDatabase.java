package com.narvalo.photoservice.security;

import com.narvalo.photoservice.repository.AlbumRepository;
import com.narvalo.photoservice.repository.AlbumSongRepository;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.JobAttemptRepository;
import com.narvalo.photoservice.repository.MediaDerivativeRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.ProcessingJobRepository;
import com.narvalo.photoservice.repository.ScanItemRepository;
import com.narvalo.photoservice.repository.ScanRepository;
import com.narvalo.photoservice.repository.RefreshTokenRepository;
import com.narvalo.photoservice.repository.SimilarDismissalRepository;
import com.narvalo.photoservice.repository.TagRepository;
import com.narvalo.photoservice.repository.UserRepository;
import org.springframework.context.ApplicationContext;

/**
 * Resets shared state between integration tests: empties the test database (children before parents) and the
 * in-memory auth rate limits, which would otherwise carry over within the shared application context. Bucket
 * objects are left behind; keys are random, so they never collide.
 */
public final class TestDatabase {

    private TestDatabase() {}

    public static void clear(ApplicationContext context) {
        context.getBean(AuthRequestRateLimiter.class).reset();
        context.getBean(LoginAttemptThrottle.class).reset();
        context.getBean(JobAttemptRepository.class).deleteAllInBatch();
        context.getBean(ProcessingJobRepository.class).deleteAllInBatch();
        context.getBean(org.springframework.jdbc.core.JdbcTemplate.class).update("delete from usage_daily; delete from usage_prices");
        context.getBean(MediaDerivativeRepository.class).deleteAllInBatch();
        context.getBean(ScanItemRepository.class).deleteAllInBatch();
        context.getBean(ScanRepository.class).deleteAllInBatch();
        context.getBean(SimilarDismissalRepository.class).deleteAll(); // also clears similar_dismissal_items
        context.getBean(AlbumSongRepository.class).deleteAll();
        context.getBean(AlbumRepository.class).deleteAll(); // also clears album_items and the album grants
        context.getBean(MediaRepository.class).deleteAll(); // also clears media_tags
        context.getBean(TagRepository.class).deleteAll(); // also clears tag_grants
        context.getBean(GroupRepository.class).deleteAll();
        context.getBean(RefreshTokenRepository.class).deleteAll();
        context.getBean(UserRepository.class).deleteAll();
    }
}
