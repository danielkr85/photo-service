package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.TagGrantsRequestDto;
import com.narvalo.photoservice.dto.request.TagRequestDto;
import com.narvalo.photoservice.dto.response.TagResponseDto;
import com.narvalo.photoservice.service.TagService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Tag administration and sharing (tag → group grants). Restricted to ADMIN by the security configuration. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/tags")
public class AdminTagController {

    private final TagService tagService;

    @PutMapping("/{id}")
    public ResponseEntity<TagResponseDto> renameTag(@PathVariable Long id, @Valid @RequestBody TagRequestDto request) {
        return ResponseEntity.ok(tagService.renameTag(id, request));
    }

    @PutMapping("/{id}/grants")
    public ResponseEntity<TagResponseDto> setGrants(@PathVariable Long id,
            @Valid @RequestBody TagGrantsRequestDto request) {
        return ResponseEntity.ok(tagService.setGrants(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTag(@PathVariable Long id) {
        tagService.deleteTag(id);
        return ResponseEntity.noContent().build();
    }
}
