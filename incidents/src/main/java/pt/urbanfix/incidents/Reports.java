package pt.urbanfix.incidents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface Reports extends JpaRepository<Report, UUID> {
    Optional<Report> findByReporterIdAndSubmissionKey(UUID reporterId, UUID submissionKey);
    List<Report> findByIncidentIdOrderByCreatedAtAscIdAsc(UUID incidentId);
    boolean existsByIncidentIdAndReporterId(UUID incidentId, UUID reporterId);
    boolean existsByBatchId(UUID batchId);
}
