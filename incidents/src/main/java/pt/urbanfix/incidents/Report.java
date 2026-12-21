package pt.urbanfix.incidents;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.*;

import pt.urbanfix.shared.IncidentContracts.ReportStatus;
import pt.urbanfix.shared.IncidentContracts.Severity;
import pt.urbanfix.shared.IncidentContracts.Submission;

@Entity
@Table(name = "report")
class Report {
    @Id UUID id;
    UUID incidentId;
    UUID reporterId;
    UUID assetId;
    UUID submissionKey;
    String fingerprint;
    UUID batchId;
    String comment;
    @Enumerated(EnumType.STRING) Severity severity;
    @Enumerated(EnumType.STRING) ReportStatus status = ReportStatus.PENDING;
    double latitude;
    double longitude;
    Instant createdAt;

    protected Report() {}

    Report(UUID incident, UUID citizen, Submission submission, UUID batch, String fingerprint, Instant now) {
        id = UUID.randomUUID();
        incidentId = incident;
        reporterId = citizen;
        assetId = submission.report().assetId();
        submissionKey = submission.key();
        this.fingerprint = fingerprint;
        batchId = batch;
        comment = submission.report().comment().strip();
        severity = submission.report().severity();
        latitude = submission.report().latitude().doubleValue();
        longitude = submission.report().longitude().doubleValue();
        createdAt = now;
    }
}
