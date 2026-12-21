package pt.urbanfix.incidents;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.IncidentContracts.State;

final class IncidentAccess {
    private IncidentAccess() {}

    static boolean staff(Incident incident, Profile viewer) {
        return switch (viewer.role()) {
            case ADMIN, MODERATOR -> true;
            case ASSET_OPERATOR -> viewer.id().equals(incident.operatorId);
            case TECHNICAL_TEAM -> viewer.id().equals(incident.teamId);
            case CITIZEN -> false;
        };
    }

    static void view(Incident incident, Profile viewer) {
        view(incident, viewer, false);
    }

    static void view(Incident incident, Profile viewer, boolean participant) {
        if (staff(incident, viewer)) {
            return;
        }
        if (viewer.role() == Role.CITIZEN && !incident.hidden && (incident.state != State.REJECTED || participant)) {
            return;
        }
        throw missing();
    }

    static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Incident or report not found.");
    }
}
