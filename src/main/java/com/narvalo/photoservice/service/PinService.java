package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.request.PinRequestDto;
import com.narvalo.photoservice.dto.request.UnlockRequestDto;
import com.narvalo.photoservice.dto.response.UnlockResponseDto;

/** The caller's PIN, which uncovers sensitive items for a short time. */
public interface PinService {

    /**
     * Chooses a PIN, or replaces it.
     *
     * @throws IllegalArgumentException if a PIN exists and neither it nor the account password was given correctly
     * @throws com.narvalo.photoservice.exception.TooManyRequestsException after too many wrong attempts
     */
    void setPin(PinRequestDto request);

    /**
     * @throws IllegalArgumentException if the PIN is wrong
     * @throws IllegalStateException if the caller has no PIN yet
     * @throws com.narvalo.photoservice.exception.TooManyRequestsException after too many wrong attempts
     */
    UnlockResponseDto unlock(UnlockRequestDto request);
}
