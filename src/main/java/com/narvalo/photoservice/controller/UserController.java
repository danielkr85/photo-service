package com.narvalo.photoservice.controller;

import com.narvalo.photoservice.dto.UserThemeDto;
import com.narvalo.photoservice.dto.request.ChangePasswordRequestDto;
import com.narvalo.photoservice.dto.request.PinRequestDto;
import com.narvalo.photoservice.dto.request.UnlockRequestDto;
import com.narvalo.photoservice.dto.response.UnlockResponseDto;
import com.narvalo.photoservice.dto.response.UserResponseDto;
import com.narvalo.photoservice.service.PinService;
import com.narvalo.photoservice.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the signed-in user's own profile.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/users/me")
public class UserController {

    private final UserService userService;
    private final PinService pinService;

    @GetMapping
    public ResponseEntity<UserResponseDto> getCurrentUser() {
        return ResponseEntity.ok(userService.getCurrentUser());
    }

    /** Saves the look the user chose for the site, so it follows them to their other devices. */
    @PutMapping("/theme")
    public ResponseEntity<UserResponseDto> setTheme(@Valid @RequestBody UserThemeDto request) {
        return ResponseEntity.ok(userService.setTheme(request));
    }

    /** Changes the password and signs the user out of every session once their access token expires. */
    @PutMapping("/password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequestDto request) {
        userService.changePassword(request);
        return ResponseEntity.noContent().build();
    }

    /** Chooses or changes the PIN that unlocks sensitive items. */
    @PutMapping("/pin")
    public ResponseEntity<Void> setPin(@Valid @RequestBody PinRequestDto request) {
        pinService.setPin(request);
        return ResponseEntity.noContent().build();
    }

    /** Exchanges the PIN for a short-lived token that uncovers sensitive items. */
    @PostMapping("/unlock")
    public ResponseEntity<UnlockResponseDto> unlock(@Valid @RequestBody UnlockRequestDto request) {
        return ResponseEntity.ok(pinService.unlock(request));
    }
}
