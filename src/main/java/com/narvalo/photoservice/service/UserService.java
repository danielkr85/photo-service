package com.narvalo.photoservice.service;

import com.narvalo.photoservice.dto.UserThemeDto;
import com.narvalo.photoservice.dto.request.ChangePasswordRequestDto;
import com.narvalo.photoservice.dto.request.CreateUserRequestDto;
import com.narvalo.photoservice.dto.request.UpdateUserRequestDto;
import com.narvalo.photoservice.dto.response.SignInLinkDto;
import com.narvalo.photoservice.dto.response.UserResponseDto;

import java.util.List;

/**
 * Service for the current user's profile and for admin user management.
 */
public interface UserService {

    UserResponseDto getCurrentUser();

    /** Remembers how the caller likes the site to look. */
    UserResponseDto setTheme(UserThemeDto theme);

    /**
     * Changes the caller's password and revokes all of their refresh tokens.
     *
     * @throws IllegalArgumentException if {@code currentPassword} is wrong
     */
    void changePassword(ChangePasswordRequestDto request);

    List<UserResponseDto> getAllUsers();

    UserResponseDto getUserById(Long id);

    /** @throws com.narvalo.photoservice.exception.DuplicateResourceException if the email is taken */
    UserResponseDto createUser(CreateUserRequestDto request);

    /**
     * Updates a user. Disabling a user or resetting their password revokes their refresh tokens.
     * A role other than ALBUM_VIEWER ends their personal link, as whoever has that would get the new role.
     *
     * @throws IllegalArgumentException if an admin tries to disable themselves or drop their own ADMIN role, or the user
     *         has no email and would get a password or another role
     */
    UserResponseDto updateUser(Long id, UpdateUserRequestDto request);

    /** @throws IllegalArgumentException if an admin tries to delete themselves */
    void deleteUser(Long id);

    /** Creates an ALBUM_VIEWER without an email, who signs in with the returned link. */
    SignInLinkDto createGuest(String displayName);

    /**
     * Gives an ALBUM_VIEWER a new personal sign-in link. An earlier one stops working, and its sessions end once their
     * access token expires.
     *
     * @throws IllegalArgumentException if the user has another role: links can be passed on, so they open only albums
     */
    SignInLinkDto createLink(Long id);

    /** Ends the user's link and the sessions started with it (once their access token expires). Fine without a link. */
    void cancelLink(Long id);

    /**
     * Creates an ADMIN with the given credentials if no admin exists yet.
     *
     * @return true if an admin was created
     */
    boolean ensureBootstrapAdmin(String email, String password);
}
