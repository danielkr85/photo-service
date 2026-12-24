package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.OwnerRequestDto;
import com.narvalo.photoservice.dto.request.SimilarDismissalRequestDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.SimilarDismissalDto;
import com.narvalo.photoservice.dto.response.SimilarPhotosDto;
import com.narvalo.photoservice.service.MediaService;
import com.narvalo.photoservice.service.SimilarPhotoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Library-wide administration. ADMIN only (security configuration). */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/media")
public class AdminMediaController {

    private final MediaService mediaService;
    private final SimilarPhotoService similarPhotoService;

    @PutMapping("/{id}/owner")
    public ResponseEntity<MediaDetailDto> transferOwnership(@PathVariable UUID id,
            @Valid @RequestBody OwnerRequestDto request) {
        return ResponseEntity.ok(mediaService.transferOwnership(id, request.ownerId()));
    }

    @GetMapping("/similar")
    public ResponseEntity<SimilarPhotosDto> similarPhotos(@RequestParam(defaultValue = "4") int distance) {
        return ResponseEntity.ok(similarPhotoService.findSimilar(distance));
    }

    @GetMapping("/similar/dismissals")
    public ResponseEntity<SimilarPhotosDto> dismissedSuggestions() {
        return ResponseEntity.ok(similarPhotoService.findDismissed());
    }

    @PostMapping("/similar/dismissals")
    public ResponseEntity<SimilarDismissalDto> dismissSuggestion(
            @Valid @RequestBody SimilarDismissalRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(similarPhotoService.dismiss(request.mediaIds()));
    }

    @DeleteMapping("/similar/dismissals/{id}")
    public ResponseEntity<Void> undismissSuggestion(@PathVariable Long id) {
        similarPhotoService.undismiss(id);
        return ResponseEntity.noContent().build();
    }
}
