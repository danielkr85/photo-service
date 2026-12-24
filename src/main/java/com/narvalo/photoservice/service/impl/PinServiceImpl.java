package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.request.PinRequestDto;
import com.narvalo.photoservice.dto.request.UnlockRequestDto;
import com.narvalo.photoservice.dto.response.UnlockResponseDto;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.security.LoginAttemptThrottle;
import com.narvalo.photoservice.security.UnlockTokens;
import com.narvalo.photoservice.service.PinService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class PinServiceImpl implements PinService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptThrottle throttle;
    private final UnlockTokens unlockTokens;
    private final CurrentUser currentUser;

    @Override
    @Transactional
    public void setPin(PinRequestDto request) {
        User user = caller();
        if (user.getPinHash() != null) {
            boolean byPin = request.currentPin() != null;
            verify(user, byPin ? request.currentPin() : request.password(),
                    byPin ? user.getPinHash() : user.getPasswordHash(),
                    byPin ? "Current PIN is incorrect" : "Password is incorrect");
        }
        user.setPinHash(passwordEncoder.encode(request.pin()));
        userRepository.save(user);
        log.info("User {} set their PIN", user.getId());
    }

    @Override
    public UnlockResponseDto unlock(UnlockRequestDto request) {
        User user = caller();
        if (user.getPinHash() == null) {
            throw new IllegalStateException("Choose a PIN first");
        }
        verify(user, request.pin(), user.getPinHash(), "PIN is incorrect");
        UnlockTokens.Issued issued = unlockTokens.issue(user.getId());
        return new UnlockResponseDto(issued.token(), issued.expiresAt());
    }

    /** A PIN is short, so guesses are limited like password logins (same limits, counted separately). */
    private void verify(User user, String secret, String hash, String message) {
        String key = "pin:" + user.getId(); // can't collide with an email
        throttle.checkAllowed(key);
        if (secret == null || hash == null || !passwordEncoder.matches(secret, hash)) {
            if (throttle.recordFailure(key)) {
                log.warn("PIN of user {} locked after too many wrong attempts", user.getId());
            }
            throw new IllegalArgumentException(message);
        }
        throttle.recordSuccess(key);
    }

    private User caller() {
        Long id = currentUser.id();
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));
    }
}
