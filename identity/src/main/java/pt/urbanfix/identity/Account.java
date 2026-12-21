package pt.urbanfix.identity;

import java.util.UUID;

import jakarta.persistence.*;
import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.AccountContracts.Theme;

@Entity
@Table(name = "account")
class Account {
    @Id UUID id;
    @Version long rowVersion;
    String email;
    String displayName;
    String phone = "";
    String passwordHash;
    @Enumerated(EnumType.STRING) Role role;
    UUID operatorId;
    boolean suspended;
    long tokenVersion;
    @Enumerated(EnumType.STRING) Theme theme = Theme.SYSTEM;
    boolean showMap = true;
    int searchRadius = 2500;
    String defaultZone = "";

    protected Account() {}

    Account(UUID id, String email, String displayName, String passwordHash, Role role, UUID operatorId) {
        this.id = id;
        this.email = email;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.role = role;
        this.operatorId = operatorId;
    }

    Profile profile() {
        return new Profile(id, displayName, email, phone, role, operatorId, suspended, theme, showMap,
                searchRadius, defaultZone);
    }
}
