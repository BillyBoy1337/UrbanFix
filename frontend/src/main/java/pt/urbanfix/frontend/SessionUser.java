package pt.urbanfix.frontend;

import java.security.Principal;
import java.util.UUID;

record SessionUser(UUID id, String email, String token) implements Principal {
    @Override
    public String getName() {
        return email;
    }

    String authorization() {
        return "Bearer " + token;
    }

    @Override
    public String toString() {
        return "SessionUser[" + id + "]";
    }
}
