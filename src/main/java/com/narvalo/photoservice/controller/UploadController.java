package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.UploadCompleteRequestDto;
import com.narvalo.photoservice.dto.request.UploadRequestDto;
import com.narvalo.photoservice.dto.response.MediaDetailDto;
import com.narvalo.photoservice.dto.response.UploadResponseDto;
import com.narvalo.photoservice.service.UploadService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Uploads go straight from the browser to the bucket; these endpoints only start and finish them. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/uploads")
public class UploadController {

    private final UploadService uploadService;

    @PostMapping
    public ResponseEntity<UploadResponseDto> startUpload(@Valid @RequestBody UploadRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(uploadService.startUpload(request));
    }

    @PostMapping("/{id}/complete")
    public ResponseEntity<MediaDetailDto> completeUpload(@PathVariable UUID id,
            @Valid @RequestBody UploadCompleteRequestDto request) {
        return ResponseEntity.ok(uploadService.completeUpload(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> abortUpload(@PathVariable UUID id) {
        uploadService.abortUpload(id);
        return ResponseEntity.noContent().build();
    }
}
