package pt.urbanfix.incidents;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.FeignProblems;
import pt.urbanfix.shared.IncidentContracts.ReportStatus;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.InternalAccess;
import pt.urbanfix.shared.PhotoContracts.UploadBatch;
import pt.urbanfix.shared.WorkflowContracts.Change;
import pt.urbanfix.shared.WorkflowContracts.ReportDecision;
import pt.urbanfix.shared.WorkflowContracts.Reputation;

@Service
class WorkflowService {
    private final Incidents incidents;
    private final Reports reports;
    private final IncidentQuery queries;
    private final JdbcClient database;
    private final ReportingClients.Teams teams;
    private final ReportingClients.Photos photos;
    private final InternalAccess internal;

    WorkflowService(Incidents incidents, Reports reports, IncidentQuery queries, JdbcClient database,
                    ReportingClients.Teams teams, ReportingClients.Photos photos, InternalAccess internal) {
        this.incidents = incidents;
        this.reports = reports;
        this.queries = queries;
        this.database = database;
        this.teams = teams;
        this.photos = photos;
        this.internal = internal;
    }

    static List<State> options(Incident incident, Profile actor) {
        if (!IncidentAccess.staff(incident, actor) || incident.hidden) {
            return List.of();
        }
        return switch (actor.role()) {
            case MODERATOR -> switch (incident.state) {
                case NEW -> List.of(State.VALIDATED, State.REJECTED);
                case VALIDATED, ASSIGNED, IN_PROGRESS -> List.of(State.REJECTED);
                default -> List.of();
            };
            case ASSET_OPERATOR -> switch (incident.state) {
                case VALIDATED -> List.of(State.ASSIGNED);
                case RESOLVED -> List.of(State.CLOSED);
                default -> List.of();
            };
            case TECHNICAL_TEAM -> switch (incident.state) {
                case ASSIGNED -> List.of(State.IN_PROGRESS);
                case IN_PROGRESS -> List.of(State.RESOLVED);
                default -> List.of();
            };
            default -> List.of();
        };
    }

    @Transactional
    void change(UUID id, Profile actor, String authorization, Change change) {
        var incident = incidents.lock(id).orElseThrow(IncidentAccess::missing);
        if (!IncidentAccess.staff(incident, actor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot change this incident.");
        }
        if (!options(incident, actor).contains(change.nextState())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This role cannot make that transition from the current state.");
        }
        if (change.teamId() != null && change.nextState() != State.ASSIGNED
                || change.resolutionPhoto() != null && change.nextState() != State.RESOLVED) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A team or photo was supplied for an incompatible transition.");
        }

        if (change.nextState() == State.VALIDATED && !database.sql("""
                SELECT EXISTS(SELECT 1 FROM report WHERE incident_id=:id AND status='ACCEPTED')
                """).param("id", id).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Accept at least one report before validating this incident.");
        }
        if (change.nextState() == State.ASSIGNED) {
            assign(incident, authorization, change.teamId());
        }
        if (change.nextState() == State.RESOLVED) {
            incident.resolvedAt = Instant.now();
            if (change.resolutionPhoto() != null) {
                resolutionPhoto(incident, change.resolutionPhoto());
            }
        }
        move(incident, actor.id(), change.nextState(), change.reason().strip());
    }

    @Transactional
    void moderate(UUID incidentId, UUID reportId, Profile actor, ReportDecision decision) {
        var incident = incidents.lock(incidentId).orElseThrow(IncidentAccess::missing);
        var report = reports.findById(reportId).filter(value -> value.incidentId.equals(incidentId))
                .orElseThrow(IncidentAccess::missing);
        if (decision.status() == ReportStatus.PENDING || report.status == ReportStatus.REJECTED
                && decision.status() != ReportStatus.REJECTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This moderation decision is unavailable.");
        }
        if (report.status == decision.status()) {
            return;
        }
        report.status = decision.status();
        reports.flush();
        database.sql("""
                INSERT INTO report_decision(report_id,moderator_id,status,reason) VALUES(:report,:actor,:status,:reason)
                """).param("report", reportId).param("actor", actor.id()).param("status", decision.status().name())
                .param("reason", decision.reason().strip()).update();
        if (incident.active() && queries.card(incidentId).reportCount() == 0) {
            move(incident, actor.id(), State.REJECTED, "All reports were rejected by moderation");
        }
    }

    @Transactional
    void hide(UUID id, boolean hidden) {
        var incident = incidents.lock(id).orElseThrow(IncidentAccess::missing);
        incident.hidden = hidden;
    }

    Reputation reputation(UUID id) {
        return database.sql("""
                SELECT count(*) FILTER (WHERE status='ACCEPTED')::int AS accepted,
                       count(*) FILTER (WHERE status='REJECTED')::int AS rejected FROM report WHERE reporter_id=:id
                """).param("id", id).query((row, number) -> {
                    int accepted = row.getInt("accepted");
                    int rejected = row.getInt("rejected");
                    return new Reputation(accepted - rejected, accepted, rejected);
                }).single();
    }

    private void assign(Incident incident, String authorization, UUID teamId) {
        try {
            if (teamId == null || teams.owned(authorization).stream().noneMatch(team -> team.id().equals(teamId))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose an active team belonging to your operator account.");
            }
        } catch (FeignException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The team roster is temporarily unavailable.");
        }
        incident.teamId = teamId;
    }

    private void resolutionPhoto(Incident incident, byte[] image) {
        try {
            UUID batch = UUID.randomUUID();
            incident.resolutionPhoto = photos.save(internal.credential(), new UploadBatch(batch, List.of(image)))
                    .photoIds().getFirst();
            incident.resolutionBatch = batch;
        } catch (FeignException.BadRequest invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, FeignProblems.detail(invalid,
                    "Attach a valid JPEG or PNG of up to 5 MB."));
        } catch (FeignException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Photo storage is temporarily unavailable.");
        }
    }

    private void move(Incident incident, UUID actor, State state, String reason) {
        var previous = incident.state;
        incident.state = state;
        queries.transition(incident.id, actor, previous, state, reason, Instant.now());
    }
}
