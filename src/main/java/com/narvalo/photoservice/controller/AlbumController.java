package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.AlbumCreateRequestDto;
import com.narvalo.photoservice.dto.request.AlbumSharingRequestDto;
import com.narvalo.photoservice.dto.request.AlbumSongRequestDto;
import com.narvalo.photoservice.dto.request.AlbumUpdateRequestDto;
import com.narvalo.photoservice.dto.request.UploadCompleteRequestDto;
import com.narvalo.photoservice.dto.response.AlbumDto;
import com.narvalo.photoservice.dto.response.AlbumSharingOptionsDto;
import com.narvalo.photoservice.dto.response.AlbumSongUploadDto;
import com.narvalo.photoservice.dto.response.AlbumSummaryDto;
import com.narvalo.photoservice.service.AlbumService;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Themed albums. Looking is open to every signed-in user (for the albums they may see); everything else needs the
 * USER or ADMIN role, set in the security configuration.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/albums")
public class AlbumController {

    private final AlbumService albumService;

    @GetMapping
    public ResponseEntity<List<AlbumSummaryDto>> listAlbums() {
        return ResponseEntity.ok(albumService.listAlbums());
    }

    @GetMapping("/{id}")
    public ResponseEntity<AlbumDto> getAlbum(@PathVariable UUID id) {
        return ResponseEntity.ok(albumService.getAlbum(id));
    }

    @PostMapping
    public ResponseEntity<AlbumDto> createAlbum(@Valid @RequestBody AlbumCreateRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(albumService.createAlbum(request));
    }

    /** Saves the whole content: title, theme, pages and music. */
    @PutMapping("/{id}")
    public ResponseEntity<AlbumDto> updateAlbum(@PathVariable UUID id,
            @Valid @RequestBody AlbumUpdateRequestDto request) {
        return ResponseEntity.ok(albumService.updateAlbum(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteAlbum(@PathVariable UUID id) {
        albumService.deleteAlbum(id);
        return ResponseEntity.noContent().build();
    }

    /** The groups and people an album can be shared with. */
    @GetMapping("/sharing-options")
    public ResponseEntity<AlbumSharingOptionsDto> sharingOptions() {
        return ResponseEntity.ok(albumService.sharingOptions());
    }

    @PutMapping("/{id}/sharing")
    public ResponseEntity<AlbumDto> setSharing(@PathVariable UUID id,
            @Valid @RequestBody AlbumSharingRequestDto request) {
        return ResponseEntity.ok(albumService.setSharing(id, request));
    }

    @PostMapping("/{id}/songs")
    public ResponseEntity<AlbumSongUploadDto> startSong(@PathVariable UUID id,
            @Valid @RequestBody AlbumSongRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(albumService.startSong(id, request));
    }

    @PostMapping("/{id}/songs/{songId}/complete")
    public ResponseEntity<AlbumDto> completeSong(@PathVariable UUID id, @PathVariable UUID songId,
            @Valid @RequestBody UploadCompleteRequestDto request) {
        return ResponseEntity.ok(albumService.completeSong(id, songId, request));
    }

    @DeleteMapping("/{id}/songs/{songId}")
    public ResponseEntity<AlbumDto> deleteSong(@PathVariable UUID id, @PathVariable UUID songId) {
        return ResponseEntity.ok(albumService.deleteSong(id, songId));
    }
}
