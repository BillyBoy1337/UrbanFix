package pt.urbanfix.incidents;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.IncidentContracts.IncidentDetails;
import pt.urbanfix.shared.IncidentContracts.ReportStatus;
import pt.urbanfix.shared.IncidentContracts.ReportView;
import pt.urbanfix.shared.InternalAccess;

@Service
class IncidentReadService {
    private final Incidents incidents;
    private final Reports reports;
    private final IncidentQuery queries;
    private final JdbcClient database;
    private final ReportingClients.Photos photos;
    private final InternalAccess internal;

    IncidentReadService(Incidents incidents, Reports reports, IncidentQuery queries, JdbcClient database,
                        ReportingClients.Photos photos, InternalAccess internal) {
        this.incidents = incidents;
        this.reports = reports;
        this.queries = queries;
        this.database = database;
        this.photos = photos;
        this.internal = internal;
    }

    @Transactional(readOnly = true)
    IncidentDetails details(UUID id, Profile viewer) {
        var incident = find(id);
        boolean confirmed = confirmed(id, viewer.id());
        IncidentAccess.view(incident, viewer, confirmed || reports.existsByIncidentIdAndReporterId(id, viewer.id())
                || complained(id, viewer.id()));
        boolean staff = IncidentAccess.staff(incident, viewer);
        var views = reports.findByIncidentIdOrderByCreatedAtAscIdAsc(id).stream()
                .filter(report -> report.status != ReportStatus.REJECTED || staff || report.reporterId.equals(viewer.id()))
                .map(report -> {
                    // The reporter and their position are personal data. Other citizens see only the evidence.
                    boolean identified = staff || report.reporterId.equals(viewer.id());
                    return new ReportView(report.id, identified ? report.reporterId : null,
                            report.comment, report.severity, report.status, identified ? report.latitude : null,
                            identified ? report.longitude : null, report.createdAt, queries.photos(report.id));
                }).toList();
        var card = queries.card(id);
        var history = queries.history(id);
        if (!staff) {
            card = card.withoutStaffAccounts();
            history = history.stream().map(event -> event.withoutActorUnless(viewer.id())).toList();
        }
        return new IncidentDetails(card, confirmed, views, history, incident.resolutionPhoto,
                WorkflowService.options(incident, viewer));
    }

    @Transactional
    void confirm(UUID id, Profile citizen) {
        var incident = incidents.lock(id).orElseThrow(IncidentAccess::missing);
        IncidentAccess.view(incident, citizen);
        if (!incident.active()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active incidents can be confirmed.");
        }
        database.sql("""
                INSERT INTO confirmation(incident_id, citizen_id) VALUES(:id,:citizen) ON CONFLICT DO NOTHING
                """).param("id", id).param("citizen", citizen.id()).update();
    }

    ResponseEntity<byte[]> photo(UUID id, Profile viewer, boolean thumbnail) {
        var report = database.sql("SELECT report_id FROM report_photo WHERE photo_id=:id").param("id", id)
                .query(UUID.class).optional().flatMap(reports::findById).orElse(null);
        if (report != null) {
            var incident = find(report.incidentId);
            IncidentAccess.view(incident, viewer, report.reporterId.equals(viewer.id()));
            if (report.status == ReportStatus.REJECTED && !report.reporterId.equals(viewer.id())
                    && !IncidentAccess.staff(incident, viewer)) {
                throw IncidentAccess.missing();
            }
        } else {
            UUID incident = database.sql("SELECT id FROM incident WHERE resolution_photo=:id")
                    .param("id", id).query(UUID.class).optional().orElseThrow(IncidentAccess::missing);
            IncidentAccess.view(find(incident), viewer);
        }
        return photos.read(internal.credential(), id, thumbnail);
    }

    boolean hasPhotoBatch(UUID id) {
        return reports.existsByBatchId(id) || database.sql("SELECT EXISTS(SELECT 1 FROM incident WHERE resolution_batch=:id)")
                .param("id", id).query(Boolean.class).single();
    }

    private boolean confirmed(UUID incident, UUID citizen) {
        return database.sql("SELECT EXISTS(SELECT 1 FROM confirmation WHERE incident_id=:id AND citizen_id=:citizen)")
                .param("id", incident).param("citizen", citizen).query(Boolean.class).single();
    }

    private boolean complained(UUID incident, UUID citizen) {
        return database.sql("SELECT EXISTS(SELECT 1 FROM complaint WHERE incident_id=:id AND citizen_id=:citizen)")
                .param("id", incident).param("citizen", citizen).query(Boolean.class).single();
    }

    private Incident find(UUID id) {
        return incidents.findById(id).orElseThrow(IncidentAccess::missing);
    }
}
