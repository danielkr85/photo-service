package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.BulkSensitiveRequestDto;
import com.narvalo.photoservice.dto.request.BulkTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaIdsRequestDto;
import com.narvalo.photoservice.dto.request.MediaQuery;
import com.narvalo.photoservice.dto.request.MediaTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaUpdateRequestDto;
import com.narvalo.photoservice.dto.response.BulkTagsResponseDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaFacetsDto;
import com.narvalo.photoservice.dto.response.MediaDaysPageDto;
import com.narvalo.photoservice.dto.response.MediaPageDto;
import com.narvalo.photoservice.dto.response.MediaSummaryDto;
import com.narvalo.photoservice.dto.response.TimelineMonthDto;
import com.narvalo.photoservice.dto.response.UpdatedCountDto;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.service.MediaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The library: browsing for everyone (visibility rules apply), changes for owners. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/media")
public class MediaController {

    private final MediaService mediaService;

    @GetMapping
    public ResponseEntity<MediaPageDto> listMedia(@RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int size, Filters filters) {
        return ResponseEntity.ok(mediaService.listMedia(filters.toQuery(cursor, size)));
    }

    /** The library a day at a time: counts and a stable sample per day. Takes the listing's filters. */
    @GetMapping("/days")
    public ResponseEntity<MediaDaysPageDto> listDays(@RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "10") int days, @RequestParam(defaultValue = "8") int sample,
            Filters filters) {
        return ResponseEntity.ok(mediaService.listDays(filters.toQuery(cursor, 0), days, sample));
    }

    /** Current summaries of some items, e.g. to refresh those still processing in one request. */
    @GetMapping("/summaries")
    public ResponseEntity<List<MediaSummaryDto>> summaries(@RequestParam List<UUID> ids) {
        return ResponseEntity.ok(mediaService.summaries(ids));
    }

    /** The caller's own items among everything matching the filters: what "select all" selects. */
    @GetMapping("/ids")
    public ResponseEntity<List<UUID>> ownIds(Filters filters) {
        return ResponseEntity.ok(mediaService.ownIds(filters.toQuery(null, 0)));
    }

    /** Items per month, for jumping to a date. Takes the same filters as the listing. */
    @GetMapping("/timeline")
    public ResponseEntity<List<TimelineMonthDto>> timeline(Filters filters) {
        return ResponseEntity.ok(mediaService.timeline(filters.toQuery(null, 0)));
    }

    @GetMapping("/facets")
    public ResponseEntity<MediaFacetsDto> facets() {
        return ResponseEntity.ok(mediaService.facets());
    }

    @GetMapping("/{id}")
    public ResponseEntity<MediaDetailDto> getMedia(@PathVariable UUID id) {
        return ResponseEntity.ok(mediaService.getMedia(id));
    }

    @PatchMapping("/{id}")
    public ResponseEntity<MediaDetailDto> updateMedia(@PathVariable UUID id,
            @Valid @RequestBody MediaUpdateRequestDto request) {
        return ResponseEntity.ok(mediaService.updateMedia(id, request));
    }

    @PutMapping("/{id}/tags")
    public ResponseEntity<MediaDetailDto> setTags(@PathVariable UUID id,
            @Valid @RequestBody MediaTagsRequestDto request) {
        return ResponseEntity.ok(mediaService.setTags(id, request));
    }

    @PostMapping("/bulk/tags")
    public ResponseEntity<BulkTagsResponseDto> bulkTags(@Valid @RequestBody BulkTagsRequestDto request) {
        return ResponseEntity.ok(mediaService.bulkTags(request));
    }

    /** Marks items as sensitive (needs a PIN to be set) or not (needs the caller to have unlocked). */
    @PostMapping("/bulk/sensitive")
    public ResponseEntity<UpdatedCountDto> bulkSensitive(@Valid @RequestBody BulkSensitiveRequestDto request) {
        return ResponseEntity.ok(new UpdatedCountDto(
                mediaService.setSensitive(request.mediaIds(), request.sensitive())));
    }

    /** Moves the item to the trash; it is removed for good after the retention period. */
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> trash(@PathVariable UUID id) {
        mediaService.trash(Set.of(id));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/restore")
    public ResponseEntity<MediaDetailDto> restore(@PathVariable UUID id) {
        mediaService.getMedia(id); // a locked item can't be returned: refuse (423) before restoring it
        mediaService.restore(Set.of(id));
        return ResponseEntity.ok(mediaService.getMedia(id));
    }

    @PostMapping("/bulk/trash")
    public ResponseEntity<UpdatedCountDto> bulkTrash(@Valid @RequestBody MediaIdsRequestDto request) {
        return ResponseEntity.ok(new UpdatedCountDto(mediaService.trash(request.mediaIds())));
    }

    @PostMapping("/bulk/restore")
    public ResponseEntity<UpdatedCountDto> bulkRestore(@Valid @RequestBody MediaIdsRequestDto request) {
        return ResponseEntity.ok(new UpdatedCountDto(mediaService.restore(request.mediaIds())));
    }

    /** Query parameters shared by the listing and the timeline; see {@link MediaQuery}. */
    record Filters(
            MediaType type,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            List<Long> tags,
            String tagMode,
            String owner,
            Boolean untagged,
            String q,
            String camera,
            Boolean hasLocation,
            Boolean sensitive,
            Boolean trash) {

        MediaQuery toQuery(String cursor, int size) {
            return new MediaQuery(cursor, size, type, from, to, tags, tagMode, owner, Boolean.TRUE.equals(untagged),
                    q, camera, Boolean.TRUE.equals(hasLocation), Boolean.TRUE.equals(sensitive),
                    Boolean.TRUE.equals(trash));
        }
    }
}
