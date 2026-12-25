package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.request.CreateUserRequestDto;
import com.narvalo.photoservice.dto.request.UpdateUserRequestDto;
import com.narvalo.photoservice.dto.response.SignInLinkDto;
import com.narvalo.photoservice.dto.response.UserResponseDto;
import com.narvalo.photoservice.service.UserService;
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

/**
 * REST controller for user management. Restricted to ADMIN by the security configuration.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final UserService userService;

    @GetMapping
    public ResponseEntity<List<UserResponseDto>> getAllUsers() {
        return ResponseEntity.ok(userService.getAllUsers());
    }

    @GetMapping("/{id}")
    public ResponseEntity<UserResponseDto> getUser(@PathVariable Long id) {
        return ResponseEntity.ok(userService.getUserById(id));
    }

    @PostMapping
    public ResponseEntity<UserResponseDto> createUser(@Valid @RequestBody CreateUserRequestDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.createUser(request));
    }

    @PutMapping("/{id}")
    public ResponseEntity<UserResponseDto> updateUser(@PathVariable Long id,
            @Valid @RequestBody UpdateUserRequestDto request) {
        return ResponseEntity.ok(userService.updateUser(id, request));
    }

    /** Gives an albums-only user a new personal sign-in link, in place of any earlier one. */
    @PostMapping("/{id}/link")
    public ResponseEntity<SignInLinkDto> createLink(@PathVariable Long id) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.createLink(id));
    }

    @DeleteMapping("/{id}/link")
    public ResponseEntity<Void> cancelLink(@PathVariable Long id) {
        userService.cancelLink(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteUser(@PathVariable Long id) {
        userService.deleteUser(id);
        return ResponseEntity.noContent().build();
    }
}
