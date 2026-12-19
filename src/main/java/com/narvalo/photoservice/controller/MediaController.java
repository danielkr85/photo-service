package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.BulkTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaQuery;
import com.narvalo.photoservice.dto.request.MediaTagsRequestDto;
import com.narvalo.photoservice.dto.request.MediaUpdateRequestDto;
import com.narvalo.photoservice.dto.response.BulkTagsResponseDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.MediaPageDto;
import com.narvalo.photoservice.entity.MediaType;
import com.narvalo.photoservice.service.MediaService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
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
import java.util.UUID;

/** The library: browsing for everyone (visibility rules apply), changes for owners. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/media")
public class MediaController {

    private final MediaService mediaService;

    @GetMapping
    public ResponseEntity<MediaPageDto> listMedia(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(required = false) MediaType type,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) List<Long> tags,
            @RequestParam(defaultValue = "any") String tagMode,
            @RequestParam(required = false) String owner,
            @RequestParam(defaultValue = "false") boolean untagged,
            @RequestParam(required = false) String q) {
        return ResponseEntity.ok(mediaService.listMedia(
                new MediaQuery(cursor, size, type, from, to, tags, tagMode, owner, untagged, q)));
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
}
