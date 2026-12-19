package com.narvalo.photoservice.dto.request;

import com.narvalo.photoservice.entity.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO for an admin creating a user. Creating a user is also what allows an email to sign in with Google.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateUserRequestDto {

    @NotBlank(message = "Email is required")
    @Email(message = "Email must be a valid email address")
    private String email;

    @NotBlank(message = "Display name is required")
    private String displayName;

    /** Optional: leave out to create a Google-only user who signs in with "Sign in with Google". */
    @Size(min = 12, max = 72, message = "Password must be between 12 and 72 characters")
    private String password;

    @NotNull(message = "Role is required")
    private UserRole role;

    @Override
    public String toString() {
        return "CreateUserRequestDto(email=" + email + ", role=" + role + ")"; // never print the password
    }
}
