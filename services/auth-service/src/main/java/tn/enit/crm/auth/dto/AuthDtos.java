package tn.enit.crm.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import tn.enit.crm.auth.domain.Role;
import tn.enit.crm.auth.domain.User;

/** DTO exposés par l'API REST d'auth-service (les entités JPA ne sortent jamais du service). */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) { }

    public record TokenResponse(String accessToken, String tokenType, long expiresIn, UserResponse user) { }

    public record CreateUserRequest(
            @NotBlank @Email String email,
            @NotBlank @Size(max = 120) String fullName,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotNull Role role) { }

    public record UserResponse(Long id, String email, String fullName, Role role, boolean active, Instant createdAt) {

        public static UserResponse from(User u) {
            return new UserResponse(u.getId(), u.getEmail(), u.getFullName(), u.getRole(), u.isActive(),
                    u.getCreatedAt());
        }
    }
}
