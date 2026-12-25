package com.narvalo.photoservice.service.impl;

import com.narvalo.photoservice.config.SecurityProperties;
import com.narvalo.photoservice.dto.request.ChangePasswordRequestDto;
import com.narvalo.photoservice.dto.request.CreateUserRequestDto;
import com.narvalo.photoservice.dto.request.UpdateUserRequestDto;
import com.narvalo.photoservice.dto.response.UserResponseDto;
import com.narvalo.photoservice.entity.User;
import com.narvalo.photoservice.entity.UserRole;
import com.narvalo.photoservice.exception.DuplicateResourceException;
import com.narvalo.photoservice.repository.GroupRepository;
import com.narvalo.photoservice.repository.RefreshTokenRepository;
import com.narvalo.photoservice.repository.UserRepository;
import com.narvalo.photoservice.security.CurrentUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link UserServiceImpl}.
 */
@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    private static final Instant NOW = Instant.parse("2024-01-01T12:00:00Z");
    private static final Long ADMIN_ID = 1L;
    private static final Long USER_ID = 2L;

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private GroupRepository groupRepository;

    @Mock
    private com.narvalo.photoservice.repository.MediaRepository mediaRepository;

    @Mock
    private com.narvalo.photoservice.repository.ScanRepository scanRepository;

    @Mock
    private com.narvalo.photoservice.repository.AlbumRepository albumRepository;

    @Mock
    private CurrentUser currentUser;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    private UserServiceImpl userService;

    private User user;

    @BeforeEach
    void setUp() {
        userService = new UserServiceImpl(userRepository, refreshTokenRepository, groupRepository, mediaRepository, scanRepository,
                albumRepository,
                passwordEncoder, currentUser,
                new SecurityProperties("unused", Duration.ofMinutes(15), Duration.ofDays(14), Duration.ofDays(365), true,
                        List.of(), new SecurityProperties.BootstrapAdmin(null, null),
                        new SecurityProperties.Google(null),
                        new SecurityProperties.RateLimit(20, 5, Duration.ofMinutes(15))),
                Clock.fixed(NOW, ZoneOffset.UTC));
        user = User.builder()
                .id(USER_ID)
                .email("bob@example.com")
                .displayName("Bob")
                .passwordHash(passwordEncoder.encode("old-password-123"))
                .role(UserRole.USER)
                .enabled(true)
                .build();
    }

    @Test
    void changePassword_correctCurrentPassword_updatesHashAndRevokesSessions() {
        when(currentUser.id()).thenReturn(USER_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.changePassword(new ChangePasswordRequestDto("old-password-123", "new-password-456"));

        assertTrue(passwordEncoder.matches("new-password-456", user.getPasswordHash()));
        verify(refreshTokenRepository).revokeAllForUser(USER_ID, NOW);
    }

    @Test
    void changePassword_wrongCurrentPassword_throwsAndKeepsSessions() {
        when(currentUser.id()).thenReturn(USER_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        assertThrows(IllegalArgumentException.class,
                () -> userService.changePassword(new ChangePasswordRequestDto("wrong", "new-password-456")));

        assertTrue(passwordEncoder.matches("old-password-123", user.getPasswordHash()));
        verify(refreshTokenRepository, never()).revokeAllForUser(anyLong(), any());
    }

    @Test
    void createUser_normalizesEmailAndHashesPassword() {
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.existsByEmail("carol@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponseDto created = userService.createUser(
                new CreateUserRequestDto(" Carol@Example.com ", "Carol", "carol-password-1", UserRole.USER));

        assertEquals("carol@example.com", created.getEmail());
        assertTrue(created.isEnabled());
        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertTrue(passwordEncoder.matches("carol-password-1", saved.getValue().getPasswordHash()));
    }

    @Test
    void createUser_withoutPassword_createsGoogleOnlyUser() {
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.existsByEmail("pat@gmail.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserResponseDto created = userService.createUser(
                new CreateUserRequestDto("pat@gmail.com", "Pat", null, UserRole.USER));

        assertFalse(created.isPasswordLogin());
        assertFalse(created.isGoogleLinked());
    }

    @Test
    void createUser_duplicateEmail_throws() {
        when(userRepository.existsByEmail("bob@example.com")).thenReturn(true);

        assertThrows(DuplicateResourceException.class, () -> userService.createUser(
                new CreateUserRequestDto("BOB@example.com", "Bob", "bob-password-12", UserRole.USER)));
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUser_disablingUser_revokesTheirSessions() {
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        userService.updateUser(USER_ID, new UpdateUserRequestDto("Bob", UserRole.USER, false, null));

        assertFalse(user.isEnabled());
        verify(refreshTokenRepository).revokeAllForUser(USER_ID, NOW);
    }

    @Test
    void updateUser_passwordReset_updatesHashAndRevokesSessions() {
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        userService.updateUser(USER_ID, new UpdateUserRequestDto("Bob", UserRole.USER, true, "reset-password-1"));

        assertTrue(passwordEncoder.matches("reset-password-1", user.getPasswordHash()));
        verify(refreshTokenRepository).revokeAllForUser(USER_ID, NOW);
    }

    @Test
    void updateUser_profileOnly_keepsSessions() {
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        userService.updateUser(USER_ID, new UpdateUserRequestDto("Robert", UserRole.ADMIN, true, null));

        assertEquals("Robert", user.getDisplayName());
        assertEquals(UserRole.ADMIN, user.getRole());
        verify(refreshTokenRepository, never()).revokeAllForUser(anyLong(), any());
    }

    @Test
    void updateUser_adminDemotingOrDisablingThemselves_throws() {
        User admin = User.builder().id(ADMIN_ID).email("admin@example.com").displayName("Admin")
                .role(UserRole.ADMIN).enabled(true).build();
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.findById(ADMIN_ID)).thenReturn(Optional.of(admin));

        assertThrows(IllegalArgumentException.class, () -> userService.updateUser(ADMIN_ID,
                new UpdateUserRequestDto("Admin", UserRole.USER, true, null)));
        assertThrows(IllegalArgumentException.class, () -> userService.updateUser(ADMIN_ID,
                new UpdateUserRequestDto("Admin", UserRole.ADMIN, false, null)));
        verify(userRepository, never()).save(any());
    }

    @Test
    void deleteUser_removesTokensAndSharesThenUser() {
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));

        userService.deleteUser(USER_ID);

        verify(refreshTokenRepository).deleteAllForUser(USER_ID);
        verify(groupRepository).deleteMembershipsOfUser(USER_ID);
        verify(userRepository).delete(user);
    }

    @Test
    void deleteUser_stillOwningMedia_saysSo() {
        when(currentUser.id()).thenReturn(ADMIN_ID);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(mediaRepository.existsByOwnerId(USER_ID)).thenReturn(true);

        assertThrows(com.narvalo.photoservice.exception.DuplicateResourceException.class,
                () -> userService.deleteUser(USER_ID));
        verify(userRepository, never()).delete(any());
    }

    @Test
    void deleteUser_self_throws() {
        when(currentUser.id()).thenReturn(ADMIN_ID);

        assertThrows(IllegalArgumentException.class, () -> userService.deleteUser(ADMIN_ID));
        verify(userRepository, never()).delete(any());
    }

    @Test
    void ensureBootstrapAdmin_noAdminYet_createsEnabledAdmin() {
        when(userRepository.existsByRole(UserRole.ADMIN)).thenReturn(false);
        when(userRepository.existsByEmail("admin@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        assertTrue(userService.ensureBootstrapAdmin("Admin@Example.com", "admin-password-1"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(saved.capture());
        assertEquals("admin@example.com", saved.getValue().getEmail());
        assertEquals(UserRole.ADMIN, saved.getValue().getRole());
        assertTrue(saved.getValue().isEnabled());
    }

    @Test
    void ensureBootstrapAdmin_adminExists_doesNothing() {
        when(userRepository.existsByRole(UserRole.ADMIN)).thenReturn(true);

        assertFalse(userService.ensureBootstrapAdmin("admin@example.com", "admin-password-1"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void ensureBootstrapAdmin_shortPassword_failsStartup() {
        when(userRepository.existsByRole(UserRole.ADMIN)).thenReturn(false);

        assertThrows(IllegalStateException.class, () -> userService.ensureBootstrapAdmin("admin@example.com", "short"));
    }
}
