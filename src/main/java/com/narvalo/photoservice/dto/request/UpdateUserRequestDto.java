package com.narvalo.photoservice.dto.request;

import com.narvalo.photoservice.entity.UserRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO for an admin updating a user. {@code password} is optional: when present it resets the user's
 * password and signs them out everywhere.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateUserRequestDto {

    @NotBlank(message = "Display name is required")
    private String displayName;

    @NotNull(message = "Role is required")
    private UserRole role;

    @NotNull(message = "Enabled is required")
    private Boolean enabled;

    @Size(min = 12, max = 72, message = "Password must be between 12 and 72 characters")
    private String password;

    @Override
    public String toString() {
        return "UpdateUserRequestDto(role=" + role + ", enabled=" + enabled + ")"; // never print the password
    }
}
