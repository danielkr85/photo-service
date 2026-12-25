package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.AlbumGuestRequestDto;
import com.narvalo.photoservice.dto.request.AlbumOpenItemsRequestDto;
import com.narvalo.photoservice.dto.response.AlbumDto;
import com.narvalo.photoservice.dto.response.AlbumGuestDto;
import com.narvalo.photoservice.service.AlbumService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * What only admins do with albums. Restricted to ADMIN by the security configuration.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/albums")
public class AdminAlbumController {

    private final AlbumService albumService;

    /** Creates an albums-only account with a personal sign-in link, and shares the album with it. */
    @PostMapping("/{id}/guests")
    public ResponseEntity<AlbumGuestDto> addGuest(@PathVariable UUID id,
            @Valid @RequestBody AlbumGuestRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(albumService.addGuest(id, request));
    }

    /** Shows other people's items on the pages to everyone the album is shared with, or hides them again. */
    @PutMapping("/{id}/opened-items")
    public ResponseEntity<AlbumDto> openItems(@PathVariable UUID id,
            @Valid @RequestBody AlbumOpenItemsRequestDto request) {
        return ResponseEntity.ok(albumService.openItems(id, request));
    }
}
