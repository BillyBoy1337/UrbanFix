package pt.urbanfix.incidents;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.WorkflowContracts.*;

@Service
class CommunityService {
    private final Incidents incidents;
    private final Reports reports;
    private final JdbcClient database;

    CommunityService(Incidents incidents, Reports reports, JdbcClient database) {
        this.incidents = incidents;
        this.reports = reports;
        this.database = database;
    }

    @Transactional
    UUID complain(UUID incidentId, Profile citizen, ComplaintInput input) {
        String reason = input.reason().strip();
        var existing = database.sql("""
                SELECT id,incident_id,report_id,reason FROM complaint
                WHERE citizen_id=:citizen AND idempotency_key=:key
                """).param("citizen", citizen.id()).param("key", input.idempotencyKey())
                .query((row, index) -> new ExistingComplaint(row.getObject("id", UUID.class),
                        row.getObject("incident_id", UUID.class), row.getObject("report_id", UUID.class), row.getString("reason")))
                .optional().orElse(null);
        if (existing != null) {
            return replay(existing, incidentId, input.reportId(), reason);
        }

        var incident = incidents.findById(incidentId).orElseThrow(IncidentAccess::missing);
        IncidentAccess.view(incident, citizen, reports.existsByIncidentIdAndReporterId(incidentId, citizen.id()));
        if (input.reportId() != null && reports.findById(input.reportId())
                .filter(report -> report.incidentId.equals(incidentId)).isEmpty()) {
            throw IncidentAccess.missing();
        }
        var id = UUID.randomUUID();
        int inserted = database.sql("""
                INSERT INTO complaint(id,incident_id,report_id,citizen_id,reason,idempotency_key)
                VALUES(:id,:incident,:report,:citizen,:reason,:key)
                ON CONFLICT (citizen_id,idempotency_key) DO NOTHING
                """).param("id", id).param("incident", incidentId).param("report", input.reportId())
                .param("citizen", citizen.id()).param("reason", reason).param("key", input.idempotencyKey()).update();
        if (inserted == 1) {
            return id;
        }
        var concurrent = database.sql("""
                SELECT id,incident_id,report_id,reason FROM complaint
                WHERE citizen_id=:citizen AND idempotency_key=:key
                """).param("citizen", citizen.id()).param("key", input.idempotencyKey())
                .query((row, index) -> new ExistingComplaint(row.getObject("id", UUID.class),
                        row.getObject("incident_id", UUID.class), row.getObject("report_id", UUID.class), row.getString("reason")))
                .single();
        return replay(concurrent, incidentId, input.reportId(), reason);
    }

    private UUID replay(ExistingComplaint existing, UUID incident, UUID report, String reason) {
        if (!existing.incident().equals(incident) || !java.util.Objects.equals(existing.report(), report)
                || !existing.reason().equals(reason)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This complaint key was already used for different details.");
        }
        return existing.id();
    }

    private record ExistingComplaint(UUID id, UUID incident, UUID report, String reason) {}

    @Transactional
    UUID flagAbusiveReporter(UUID incidentId, UUID reportId, Profile moderator, AbuseFlagInput input) {
        var report = reports.findById(reportId).filter(value -> value.incidentId.equals(incidentId))
                .orElseThrow(IncidentAccess::missing);
        if (!incidents.existsById(incidentId)) {
            throw IncidentAccess.missing();
        }
        String reason = input.reason().strip();
        UUID id = UUID.randomUUID();
        int inserted = database.sql("""
                INSERT INTO abuse_flag(id,report_id,incident_id,citizen_id,moderator_id,reason)
                VALUES(:id,:report,:incident,:citizen,:moderator,:reason)
                ON CONFLICT (report_id) DO NOTHING
                """).param("id", id).param("report", reportId).param("incident", incidentId)
                .param("citizen", report.reporterId).param("moderator", moderator.id()).param("reason", reason).update();
        if (inserted == 1) {
            return id;
        }
        var existing = database.sql("SELECT id,citizen_id,reason FROM abuse_flag WHERE report_id=:report")
                .param("report", reportId).query((row, index) -> new ExistingAbuseFlag(
                        row.getObject("id", UUID.class), row.getObject("citizen_id", UUID.class), row.getString("reason"))).single();
        if (!existing.citizen().equals(report.reporterId) || !existing.reason().equals(reason)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This report already has a different abuse flag.");
        }
        return existing.id();
    }

    ApiPage<AbuseFlagView> abuseFlags(int page, int size) {
        ApiPage.validate(page, size);
        long total = database.sql("SELECT count(*) FROM abuse_flag").query(Long.class).single();
        var rows = database.sql("SELECT * FROM abuse_flag ORDER BY created_at DESC,id LIMIT :size OFFSET :offset")
                .param("size", size).param("offset", (long) page * size)
                .query((row, index) -> new AbuseFlagView(row.getObject("id", UUID.class),
                        row.getObject("report_id", UUID.class), row.getObject("incident_id", UUID.class),
                        row.getObject("citizen_id", UUID.class), row.getObject("moderator_id", UUID.class),
                        row.getString("reason"), AbuseFlagStatus.valueOf(row.getString("status")),
                        row.getObject("reviewed_by", UUID.class), row.getTimestamp("created_at").toInstant(),
                        row.getTimestamp("reviewed_at") == null ? null : row.getTimestamp("reviewed_at").toInstant())).list();
        return new ApiPage<>(rows, page, size, total);
    }

    void reviewAbuseFlag(UUID id, Profile admin) {
        if (database.sql("""
                UPDATE abuse_flag SET status='REVIEWED',reviewed_by=:admin,reviewed_at=now()
                WHERE id=:id AND status='OPEN'
                """).param("admin", admin.id()).param("id", id).update() == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This abuse flag is unavailable or already reviewed.");
        }
    }

    private record ExistingAbuseFlag(UUID id, UUID citizen, String reason) {}

    ApiPage<ComplaintView> complaints(ComplaintStatus status, int page, int size) {
        ApiPage.validate(page, size);
        var where = status == null ? "" : " WHERE status=:status";
        Map<String, ?> parameters = status == null ? Map.of() : Map.of("status", status.name());
        long total = database.sql("SELECT count(*) FROM complaint" + where).params(parameters).query(Long.class).single();
        var rows = database.sql("SELECT * FROM complaint" + where + " ORDER BY created_at,id LIMIT :size OFFSET :offset")
                .params(parameters).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> new ComplaintView(row.getObject("id", UUID.class),
                        row.getObject("incident_id", UUID.class), row.getObject("report_id", UUID.class),
                        row.getObject("citizen_id", UUID.class), row.getString("reason"), ComplaintStatus.valueOf(row.getString("status")),
                        row.getString("decision_reason"), row.getTimestamp("created_at").toInstant())).list();
        return new ApiPage<>(rows, page, size, total);
    }

    @Transactional
    void decide(UUID id, Profile moderator, ComplaintDecision decision) {
        if (decision.status() == ComplaintStatus.OPEN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose upheld or dismissed.");
        }
        int updated = database.sql("""
                UPDATE complaint SET status=:status, moderator_id=:actor, decision_reason=:reason, decided_at=now()
                WHERE id=:id AND status='OPEN'
                """).param("status", decision.status().name()).param("actor", moderator.id()).param("id", id)
                .param("reason", decision.reason().strip()).update();
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This complaint is unavailable or already reviewed.");
        }
        database.sql("INSERT INTO notification(complaint_id,recipient_id) SELECT id,citizen_id FROM complaint WHERE id=:id")
                .param("id", id).update();
    }

    ApiPage<NotificationView> inbox(UUID recipient, int page, int size) {
        return inbox(recipient, page, size, false);
    }

    ApiPage<NotificationView> inbox(UUID recipient, int page, int size, boolean unread) {
        ApiPage.validate(page, size);
        long total = database.sql("""
                SELECT count(*) FROM notification WHERE recipient_id=:recipient AND (:unread=false OR read_at IS NULL)
                """).param("recipient", recipient).param("unread", unread).query(Long.class).single();
        var rows = database.sql("""
                SELECT n.id, coalesce(t.incident_id,c.incident_id) AS incident_id, t.next_state, c.status AS complaint_status,
                       coalesce(t.reason,c.decision_reason) AS reason, n.read_at, coalesce(t.occurred_at,c.decided_at) AS occurred_at
                FROM notification n LEFT JOIN incident_transition t ON t.id=n.transition_id
                LEFT JOIN complaint c ON c.id=n.complaint_id
                WHERE n.recipient_id=:recipient AND (:unread=false OR n.read_at IS NULL)
                ORDER BY n.id DESC LIMIT :size OFFSET :offset
                """).param("recipient", recipient).param("unread", unread).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> new NotificationView(row.getLong("id"), row.getObject("incident_id", UUID.class),
                        row.getString("next_state") == null ? null : State.valueOf(row.getString("next_state")),
                        row.getString("complaint_status") == null ? null : ComplaintStatus.valueOf(row.getString("complaint_status")),
                        row.getString("reason"), row.getTimestamp("read_at") != null, row.getTimestamp("occurred_at").toInstant())).list();
        return new ApiPage<>(rows, page, size, total);
    }

    void readAll(UUID recipient) {
        database.sql("UPDATE notification SET read_at=now() WHERE recipient_id=:recipient AND read_at IS NULL")
                .param("recipient", recipient).update();
    }

    void read(UUID recipient, long id) {
        if (database.sql("""
                UPDATE notification SET read_at=coalesce(read_at,now()) WHERE id=:id AND recipient_id=:recipient
                """).param("id", id).param("recipient", recipient).update() == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found.");
        }
    }
}
