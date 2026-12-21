package pt.urbanfix.shared;

import java.util.UUID;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AccountContracts {
    private AccountContracts() {}

    public enum Role {
        CITIZEN, ASSET_OPERATOR, TECHNICAL_TEAM, MODERATOR, ADMIN
    }

    public enum Theme {
        LIGHT, DARK, SYSTEM
    }

    public record Credentials(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 72) String password) {
        @Override
        public String toString() {
            return "Credentials";
        }
    }

    public record Registration(
            @NotBlank @Size(max = 100) String displayName,
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 12, max = 72) String password) {
        @Override
        public String toString() {
            return "Registration";
        }
    }

    public record ProfileUpdate(
            @NotBlank @Size(max = 100) String displayName,
            @NotBlank @Email @Size(max = 254) String email,
            @Size(max = 32) @Pattern(regexp = "[+0-9 ()-]*") String phone,
            @NotNull Theme theme,
            boolean showMap,
            @Min(100) @Max(10000) int searchRadius,
            @Size(max = 40) String defaultZone) {}

    public record ThemeUpdate(@NotNull Theme theme) {}

    public record PasswordUpdate(
            @NotBlank @Size(max = 72) String currentPassword,
            @NotBlank @Size(min = 12, max = 72) String newPassword) {
        @Override
        public String toString() {
            return "PasswordUpdate";
        }
    }

    public record Profile(UUID id, String displayName, String email, String phone, Role role, UUID operatorId,
                          boolean suspended, Theme theme, boolean showMap, int searchRadius, String defaultZone) {}

    public record AccessToken(String accessToken, long expiresInSeconds, Profile profile) {
        @Override
        public String toString() {
            return "AccessToken";
        }
    }

    public record AccountFilters(@Size(max = 100) String query, Role role, Boolean suspended) {}

    public record OperatorOption(UUID id, String displayName, boolean suspended) {}

    public record AccountUpdate(@NotNull Role role, UUID operatorId, boolean suspended) {}
    public record SuspensionUpdate(boolean suspended) {}
    public record Team(UUID id, String displayName) {}
}
