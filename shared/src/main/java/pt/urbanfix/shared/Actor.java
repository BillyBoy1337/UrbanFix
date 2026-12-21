package pt.urbanfix.shared;

import java.util.Arrays;

import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AccountContracts.Role;

public final class Actor {
    private Actor() {}

    public static Profile require(OAuth2AuthenticatedPrincipal principal, Role... accepted) {
        Profile profile = principal == null ? null : principal.getAttribute("profile");
        if (profile == null || Arrays.stream(accepted).noneMatch(profile.role()::equals)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this action.");
        }
        return profile;
    }
}
