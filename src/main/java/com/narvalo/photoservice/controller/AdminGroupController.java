package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.GroupMembersRequestDto;
import com.narvalo.photoservice.dto.request.GroupRequestDto;
import com.narvalo.photoservice.dto.response.GroupResponseDto;
import com.narvalo.photoservice.service.GroupService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Group management. Restricted to ADMIN by the security configuration. */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/groups")
public class AdminGroupController {

    private final GroupService groupService;

    @GetMapping
    public ResponseEntity<List<GroupResponseDto>> getAllGroups() {
        return ResponseEntity.ok(groupService.getAllGroups());
    }

    @GetMapping("/{id}")
    public ResponseEntity<GroupResponseDto> getGroup(@PathVariable Long id) {
        return ResponseEntity.ok(groupService.getGroup(id));
    }

    @PostMapping
    public ResponseEntity<GroupResponseDto> createGroup(@Valid @RequestBody GroupRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(groupService.createGroup(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<GroupResponseDto> updateGroup(@PathVariable Long id,
            @Valid @RequestBody GroupRequestDto request) {
        return ResponseEntity.ok(groupService.updateGroup(id, request));
    }

    @PutMapping("/{id}/members")
    public ResponseEntity<GroupResponseDto> setMembers(@PathVariable Long id,
            @Valid @RequestBody GroupMembersRequestDto request) {
        return ResponseEntity.ok(groupService.setMembers(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteGroup(@PathVariable Long id) {
        groupService.deleteGroup(id);
        return ResponseEntity.noContent().build();
    }
}
