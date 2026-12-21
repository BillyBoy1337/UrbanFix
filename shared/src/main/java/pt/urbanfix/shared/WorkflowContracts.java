package pt.urbanfix.shared;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import pt.urbanfix.shared.IncidentContracts.ReportStatus;
import pt.urbanfix.shared.IncidentContracts.State;

public final class WorkflowContracts {
    private WorkflowContracts() {}

    public record Change(@NotNull State nextState, UUID teamId, @NotBlank @Size(max = 500) String reason,
                         byte[] resolutionPhoto) {}

    public record ReportDecision(@NotNull ReportStatus status, @NotBlank @Size(max = 500) String reason) {}

    public enum ComplaintStatus { OPEN, UPHELD, DISMISSED }
    public enum AbuseFlagStatus { OPEN, REVIEWED }

    public record ComplaintInput(@NotNull UUID idempotencyKey, UUID reportId,
                                 @NotBlank @Size(max = 500) String reason) {}
    public record ComplaintDecision(@NotNull ComplaintStatus status, @NotBlank @Size(max = 500) String reason) {}

    public record ComplaintView(UUID id, UUID incidentId, UUID reportId, UUID citizenId, String reason,
                                ComplaintStatus status, String decisionReason, Instant createdAt) {}

    public record AbuseFlagInput(@NotBlank @Size(max = 500) String reason) {}
    public record AbuseFlagView(UUID id, UUID reportId, UUID incidentId, UUID citizenId, UUID moderatorId,
                                String reason, AbuseFlagStatus status, UUID reviewedBy, Instant createdAt,
                                Instant reviewedAt) {}

    /** Describes either an incident status change or a complaint outcome. The other field is null. */
    public record NotificationView(long id, UUID incidentId, State state, ComplaintStatus complaintStatus, String message,
                                   boolean read, Instant createdAt) {}
    public record Reputation(int score, int accepted, int rejected) {}

    public enum IncidentSubset { ACTIVE, HIGH_SEVERITY_ACTIVE }
    public record AnalyticsFilter(@Min(7) @Max(90) Integer days, State state, @Min(0) @Max(3) Integer severityLevel,
                                  @Size(max = 100) String zone, @Size(max = 100) String category,
                                  @Size(max = 100) String fault, @Size(max = 120) String charger,
                                  IncidentSubset subset, @Min(0) @Max(100000) Integer page) {
        public AnalyticsFilter {
            days = days == null ? 30 : days;
            page = page == null ? 0 : page;
        }
    }
    public record AnalyticsTotals(long total, long active, long resolved, long closed, long highSeverityActive,
                                  Double resolutionSeconds) {}
    public record IncidentDay(java.time.LocalDate day, long reported, long resolved, long closed, long outstanding) {}
    public record AnalyticsIncident(UUID id, String assetName, String faultLabel, String zone, State state,
                                    int severityLevel, double priority) {}
    public record AnalyticsDashboard(AnalyticsTotals totals, List<Count> byState, List<Count> bySeverity,
                                     List<Count> byZone, List<Count> byCategory, List<Count> recurringFaults,
                                     List<Count> busiestChargers, List<IncidentDay> trend, List<HeatPoint> heat,
                                     List<AnalyticsIncident> incidents, long openAbuseFlags) {}
    public record Count(String label, long value) {}
    public record HeatPoint(double latitude, double longitude, int count) {}
    public record Statistics(List<Count> byState, List<Count> byCategory, List<Count> byZone,
                             double averageResolutionHours, List<HeatPoint> heatPoints, List<Count> recurringFaults,
                             List<Count> busiestChargers, List<Count> weeklyActivity) {}
    public record PriorityWeights(@Min(0) @Max(1000) int severity, @Min(0) @Max(1000) int reports,
                                  @Min(0) @Max(1000) int agePerDay) {}
    public record PriorityPreview(UUID incidentId, String assetName, String faultLabel, String zone,
                                  long currentScore, long proposedScore, long currentRank, long proposedRank) {}

    public record ZoneWeight(@NotBlank @Size(max = 40) String zone, @Min(0) @Max(1000) int weight) {}
}
