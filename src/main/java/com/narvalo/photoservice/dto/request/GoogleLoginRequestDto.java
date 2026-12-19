package com.narvalo.photoservice.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO for Google sign-in: the ID token ("credential") Google Identity Services gives the frontend.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GoogleLoginRequestDto {

    @NotBlank(message = "idToken is required")
    private String idToken;

    @Override
    public String toString() {
        return "GoogleLoginRequestDto()"; // never print the token
    }
}
