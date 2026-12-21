package pt.urbanfix.incidents;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;
import pt.urbanfix.shared.AssetContracts.ChargerView;
import pt.urbanfix.shared.IncidentContracts.ReportFields;
import pt.urbanfix.shared.IncidentContracts.State;

@Entity
@Table(name = "incident")
class Incident {
    @Id UUID id;
    UUID assetId;
    UUID operatorId;
    UUID teamId;
    String assetName;
    String category;
    String faultCode;
    String faultLabel;
    String zone;
    double latitude;
    double longitude;
    Double assetLatitude;
    Double assetLongitude;
    @Enumerated(EnumType.STRING) State state = State.NEW;
    Instant createdAt;
    Instant resolvedAt;
    UUID resolutionBatch;
    UUID resolutionPhoto;
    boolean hidden;

    protected Incident() {}

    Incident(ChargerView charger, ReportFields report, String faultLabel, Instant time) {
        this.id = UUID.randomUUID();
        assetId = charger.id();
        operatorId = charger.operatorId();
        assetName = charger.name();
        category = charger.category();
        faultCode = report.faultCode();
        this.faultLabel = faultLabel;
        zone = charger.zone();
        latitude = report.latitude().doubleValue();
        longitude = report.longitude().doubleValue();
        assetLatitude = charger.latitude();
        assetLongitude = charger.longitude();
        createdAt = time;
    }

    boolean active() {
        return switch (state) {
            case NEW, VALIDATED, ASSIGNED, IN_PROGRESS -> true;
            case RESOLVED, CLOSED, REJECTED -> false;
        };
    }
}
