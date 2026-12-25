package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.dto.UserThemeDto;
import com.narvalo.photoservice.dto.request.ChangePasswordRequestDto;
import com.narvalo.photoservice.dto.request.CreateUserRequestDto;
import com.narvalo.photoservice.dto.request.UpdateUserRequestDto;
import com.narvalo.photoservice.dto.response.UserResponseDto;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.exception.DuplicateResourceException;
import com.narvalo.photoservice.exception.ResourceNotFoundException;
import com.narvalo.photoservice.mapper.UserMapper;
import com.narvalo.photoservice.repository.AlbumRepository;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.MediaRepository;
import com.narvalo.photoservice.repository.RefreshTokenRepository;
import com.narvalo.photoservice.repository.ScanRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import com.narvalo.photoservice.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Implementation of the user service.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class UserServiceImpl implements UserService {

    private static final int MIN_PASSWORD_LENGTH = 12;

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final GroupRepository groupRepository;
    private final MediaRepository mediaRepository;
    private final ScanRepository scanRepository;
    private final AlbumRepository albumRepository;
    private final PasswordEncoder passwordEncoder;
    private final CurrentUser currentUser;
    private final Clock clock;

    @Override
    public UserResponseDto getCurrentUser() {
        return UserMapper.toResponse(findUser(currentUser.id()));
    }

    @Override
    @Transactional
    public UserResponseDto setTheme(UserThemeDto theme) {
        User user = findUser(currentUser.id());
        user.setThemePalette(theme.palette());
        user.setThemeBrightness(theme.brightness());
        return UserMapper.toResponse(userRepository.saveAndFlush(user));
    }

    @Override
    @Transactional
    public void changePassword(ChangePasswordRequestDto request) {
        User user = findUser(currentUser.id());
        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(request.getCurrentPassword(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Current password is incorrect");
        }
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(user.getId(), clock.instant());
        log.info("User {} changed their password; all sessions revoked", user.getId());
    }

    @Override
    public List<UserResponseDto> getAllUsers() {
        return userRepository.findAll().stream().map(UserMapper::toResponse).toList();
    }

    @Override
    public UserResponseDto getUserById(Long id) {
        return UserMapper.toResponse(findUser(id));
    }

    @Override
    @Transactional
    public UserResponseDto createUser(CreateUserRequestDto request) {
        String email = UserMapper.normalizeEmail(request.getEmail());
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateResourceException("A user with email '" + email + "' already exists");
        }
        User saved = userRepository.save(User.builder()
                .email(email)
                .displayName(request.getDisplayName().strip())
                .passwordHash(request.getPassword() != null ? passwordEncoder.encode(request.getPassword()) : null)
                .role(request.getRole())
                .enabled(true)
                .build());
        log.info("User {} created by admin {} with role {}", saved.getId(), currentUser.id(), saved.getRole());
        return UserMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public UserResponseDto updateUser(Long id, UpdateUserRequestDto request) {
        User user = findUser(id);
        if (id.equals(currentUser.id()) && (request.getRole() != UserRole.ADMIN || !request.getEnabled())) {
            throw new IllegalArgumentException("You cannot remove your own ADMIN role or disable yourself");
        }

        user.setDisplayName(request.getDisplayName().strip());
        user.setRole(request.getRole());
        user.setEnabled(request.getEnabled());
        boolean passwordReset = request.getPassword() != null;
        if (passwordReset) {
            user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        }
        User saved = userRepository.save(user);

        if (passwordReset || !saved.isEnabled()) {
            refreshTokenRepository.revokeAllForUser(id, clock.instant());
        }
        log.info("User {} updated by admin {} (role={}, enabled={}, passwordReset={})",
                id, currentUser.id(), saved.getRole(), saved.isEnabled(), passwordReset);
        return UserMapper.toResponse(saved);
    }

    @Override
    @Transactional
    public void deleteUser(Long id) {
        if (id.equals(currentUser.id())) {
            throw new IllegalArgumentException("You cannot delete yourself");
        }
        User user = findUser(id);
        if (mediaRepository.existsByOwnerId(id)) {
            throw new DuplicateResourceException("This user still owns photos or videos (the trash included). "
                    + "Transfer them to someone else first, or disable the user instead");
        }
        if (albumRepository.existsByOwnerId(id)) {
            throw new DuplicateResourceException("This user still has albums. Delete those first, "
                    + "or disable the user instead");
        }
        if (scanRepository.existsByTargetOwnerId(id)) {
            throw new DuplicateResourceException("Scans still import for this user. Delete those scans first, "
                    + "or disable the user instead");
        }
        refreshTokenRepository.deleteAllForUser(id);
        groupRepository.deleteMembershipsOfUser(id);
        userRepository.delete(user);
        log.info("User {} deleted by admin {}", id, currentUser.id());
    }

    @Override
    @Transactional
    public boolean ensureBootstrapAdmin(String email, String password) {
        if (userRepository.existsByRole(UserRole.ADMIN)) {
            return false;
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("Bootstrap admin password must be at least "
                    + MIN_PASSWORD_LENGTH + " characters");
        }
        String normalizedEmail = UserMapper.normalizeEmail(email);
        if (userRepository.existsByEmail(normalizedEmail)) {
            log.warn("Bootstrap admin not created: a non-admin user already uses that email");
            return false;
        }
        User admin = userRepository.save(User.builder()
                .email(normalizedEmail)
                .displayName("Administrator")
                .passwordHash(passwordEncoder.encode(password))
                .role(UserRole.ADMIN)
                .enabled(true)
                .build());
        log.info("Bootstrap admin created with ID: {}", admin.getId());
        return true;
    }

    private User findUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: " + id));
    }
}
