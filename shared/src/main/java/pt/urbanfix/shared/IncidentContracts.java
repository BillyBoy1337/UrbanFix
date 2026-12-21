package pt.urbanfix.shared;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class IncidentContracts {
    private IncidentContracts() {}

    public enum Severity {
        LOW(1), MEDIUM(2), HIGH(3);

        private final int level;

        Severity(int level) {
            this.level = level;
        }

        public int level() {
            return level;
        }
    }

    public enum State {
        NEW("New"), VALIDATED("Validated"), ASSIGNED("Assigned"), IN_PROGRESS("In progress"),
        RESOLVED("Resolved"), CLOSED("Closed"), REJECTED("Rejected");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum CitizenScope { REPORTED, CONFIRMED }

    public enum ChargerFaultStatus { HEALTHY, REPORTED, URGENT, REPAIR }

    public enum ReportStatus { PENDING, ACCEPTED, REJECTED }

    public record ReportFields(
            @NotNull UUID assetId,
            @NotBlank @Pattern(regexp = "[A-Z0-9_]{1,32}") String faultCode,
            @NotBlank @Size(max = 1000) String comment,
            @NotNull Severity severity,
            @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude) {}

    public record Submission(@NotNull UUID key, @NotNull @Valid ReportFields report,
                             @NotNull @Size(min = 1, max = 3) List<@NotNull byte[]> photos) {}

    public record ReportReceipt(UUID reportId, UUID incidentId) {}

    public record PriorityBreakdown(long severity, long reports, long age, long zone) {}

    /** Latitude and longitude locate the affected asset. Each report keeps the position its reporter submitted. */
    public record IncidentCard(UUID id, UUID assetId, UUID operatorId, UUID teamId, String assetName, String category,
                               String faultCode, String faultLabel, String zone, double latitude, double longitude,
                               State state, Instant createdAt, int severityLevel, int reportCount,
                               int confirmationCount, double priority, PriorityBreakdown priorityBreakdown) {
        public IncidentCard withoutStaffAccounts() {
            return new IncidentCard(id, assetId, null, null, assetName, category, faultCode, faultLabel, zone, latitude,
                    longitude, state, createdAt, severityLevel, reportCount, confirmationCount, priority, priorityBreakdown);
        }
    }

    public record ReportView(UUID id, UUID reporterId, String comment, Severity severity, ReportStatus status,
                             Double latitude, Double longitude, Instant createdAt, List<UUID> photos) {}

    public record Transition(UUID actorId, State previousState, State nextState, String reason, Instant occurredAt) {
        public Transition withoutActorUnless(UUID viewer) {
            return viewer.equals(actorId) ? this : new Transition(null, previousState, nextState, reason, occurredAt);
        }
    }

    public record IncidentDetails(IncidentCard incident, boolean confirmed, List<ReportView> reports,
                                  List<Transition> history, UUID resolutionPhoto, List<State> availableTransitions) {}
}
