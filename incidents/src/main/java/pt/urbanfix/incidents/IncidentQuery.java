package pt.urbanfix.incidents;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.IncidentContracts.ChargerFaultStatus;
import pt.urbanfix.shared.IncidentContracts.CitizenScope;
import pt.urbanfix.shared.IncidentContracts.IncidentCard;
import pt.urbanfix.shared.IncidentContracts.PriorityBreakdown;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.IncidentContracts.Severity;
import pt.urbanfix.shared.IncidentContracts.Transition;

@Repository
class IncidentQuery {
    private final JdbcClient database;

    IncidentQuery(JdbcClient database) {
        this.database = database;
    }

    void acquire(String key) {
        database.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))").param("key", key)
                .query((row, index) -> true).single();
    }

    /** The radius compares charger positions, so a report sent from elsewhere cannot join unrelated chargers. */
    UUID group(UUID operator, String category, String fault, UUID asset, double latitude, double longitude,
               int radiusMetres, Instant cutoff) {
        return database.sql("""
                SELECT id FROM incident
                WHERE operator_id=:operator AND category=:category AND fault_code=:fault
                  AND NOT hidden AND state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS') AND created_at >= :cutoff
                  AND (asset_id=:asset OR urbanfix_distance_m(coalesce(asset_latitude,latitude),
                       coalesce(asset_longitude,longitude),:lat,:lon) <= :radius)
                ORDER BY (asset_id=:asset) DESC, urbanfix_distance_m(coalesce(asset_latitude,latitude),
                       coalesce(asset_longitude,longitude),:lat,:lon), created_at, id
                LIMIT 1 FOR UPDATE
                """).param("operator", operator).param("category", category).param("fault", fault)
                .param("asset", asset).param("lat", latitude).param("lon", longitude)
                .param("radius", radiusMetres).param("cutoff", timestamp(cutoff))
                .query(UUID.class).optional().orElse(null);
    }

    IncidentCard card(UUID id) {
        return database.sql("SELECT * FROM incident_summary WHERE id=:id").param("id", id)
                .query(this::mapCard).optional().orElseThrow(IncidentAccess::missing);
    }

    ApiPage<IncidentCard> list(Profile viewer, String zone, State state, Double lat, Double lon, int radius,
                               boolean priority, int page, int size) {
        return list(viewer, zone, state, lat, lon, radius, priority, page, size, null);
    }

    ApiPage<IncidentCard> list(Profile viewer, String zone, State state, Double lat, Double lon, int radius,
                               boolean priority, int page, int size, Severity severity) {
        return list(viewer, zone, state, lat, lon, radius, priority, page, size, severity, null, null);
    }

    ApiPage<IncidentCard> list(Profile viewer, String zone, State state, Double lat, Double lon, int radius,
                               boolean priority, int page, int size, Severity severity, UUID asset, CitizenScope scope) {
        ApiPage.validate(page, size);
        if (scope != null && viewer.role() != Role.CITIZEN) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Citizen filters require a citizen account.");
        }
        var filters = new StringBuilder(switch (viewer.role()) {
            case ADMIN, MODERATOR -> "WHERE true";
            case ASSET_OPERATOR -> "WHERE operator_id=:viewer";
            case TECHNICAL_TEAM -> "WHERE team_id=:viewer";
            case CITIZEN -> """
                    WHERE NOT hidden AND (state <> 'REJECTED'
                        OR EXISTS (SELECT 1 FROM report r WHERE r.incident_id=incident_summary.id AND r.reporter_id=:viewer)
                        OR EXISTS (SELECT 1 FROM confirmation c WHERE c.incident_id=incident_summary.id AND c.citizen_id=:viewer))
                    """;
        });
        Map<String, Object> values = new HashMap<>();
        if (filters.toString().contains(":viewer")) {
            values.put("viewer", viewer.id());
        }
        if (zone != null && !zone.isBlank()) {
            filters.append(" AND lower(zone)=:zone");
            values.put("zone", zone.strip().toLowerCase(Locale.ROOT));
        }
        if (state != null) {
            filters.append(" AND state=:state");
            values.put("state", state.name());
        }
        if (asset != null) {
            filters.append(" AND asset_id=:asset");
            values.put("asset", asset);
        }
        if (scope == CitizenScope.REPORTED) {
            filters.append(" AND EXISTS (SELECT 1 FROM report r WHERE r.incident_id=incident_summary.id AND r.reporter_id=:viewer)");
        } else if (scope == CitizenScope.CONFIRMED) {
            filters.append(" AND EXISTS (SELECT 1 FROM confirmation c WHERE c.incident_id=incident_summary.id AND c.citizen_id=:viewer)");
        }
        if (severity != null) {
            filters.append(" AND severity_level=:severity");
            values.put("severity", severity.level());
        }
        if (priority) {
            filters.append(" AND NOT hidden AND state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS')");
        }
        if (lat != null || lon != null) {
            if (!coordinate(lat, 90) || !coordinate(lon, 180) || radius < 100 || radius > 10000) {
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST, "Invalid coordinates or search radius.");
            }
            filters.append(" AND urbanfix_distance_m(map_latitude,map_longitude,:lat,:lon) <= :radius");
            values.put("lat", lat);
            values.put("lon", lon);
            values.put("radius", radius);
        }
        var order = priority ? "priority DESC, created_at, id" : "created_at DESC, id";
        long total = database.sql("SELECT count(*) FROM incident_summary " + filters).params(values).query(Long.class).single();
        var cards = database.sql("SELECT * FROM incident_summary " + filters + " ORDER BY " + order + " LIMIT :size OFFSET :offset")
                .params(values).param("size", size).param("offset", (long) page * size).query(this::mapCard).list();
        if (viewer.role() == Role.CITIZEN) {
            cards = cards.stream().map(IncidentCard::withoutStaffAccounts).toList();
        }
        return new ApiPage<>(cards, page, size, total);
    }

    Map<UUID, ChargerFaultStatus> publicFaultStatuses(List<UUID> assets) {
        var result = new HashMap<UUID, ChargerFaultStatus>();
        assets.forEach(id -> result.put(id, ChargerFaultStatus.HEALTHY));
        database.sql("""
                SELECT i.asset_id, CASE
                    WHEN bool_or(i.state='IN_PROGRESS') THEN 'REPAIR'
                    WHEN bool_or(r.severity='HIGH') THEN 'URGENT'
                    ELSE 'REPORTED'
                END AS status
                FROM incident i
                JOIN report r ON r.incident_id=i.id AND r.status <> 'REJECTED'
                WHERE i.asset_id IN (:assets) AND NOT i.hidden
                  AND i.state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS')
                GROUP BY i.asset_id
                """).param("assets", assets).query((row, index) ->
                Map.entry(row.getObject("asset_id", UUID.class), ChargerFaultStatus.valueOf(row.getString("status"))))
                .list().forEach(entry -> result.put(entry.getKey(), entry.getValue()));
        return result;
    }

    void addPhoto(UUID report, UUID photo, int index) {
        database.sql("INSERT INTO report_photo(report_id, photo_id, position) VALUES(:report,:photo,:position)")
                .param("report", report).param("photo", photo).param("position", index).update();
    }

    List<UUID> photos(UUID report) {
        return database.sql("SELECT photo_id FROM report_photo WHERE report_id=:id ORDER BY position")
                .param("id", report).query(UUID.class).list();
    }

    List<Transition> history(UUID incident) {
        return database.sql("SELECT * FROM incident_transition WHERE incident_id=:id ORDER BY id")
                .param("id", incident).query((row, index) -> new Transition(row.getObject("actor_id", UUID.class),
                        row.getString("previous_state") == null ? null : State.valueOf(row.getString("previous_state")),
                        State.valueOf(row.getString("next_state")), row.getString("reason"),
                        row.getTimestamp("occurred_at").toInstant())).list();
    }

    void transition(UUID incident, UUID actor, State previous, State next, String reason, Instant now) {
        long event = database.sql("""
                INSERT INTO incident_transition(incident_id, actor_id, previous_state, next_state, reason, occurred_at)
                VALUES(:incident,:actor,:previous,:next,:reason,:time) RETURNING id
                """).param("incident", incident).param("actor", actor).param("previous", previous == null ? null : previous.name())
                .param("next", next.name()).param("reason", reason).param("time", timestamp(now)).query(Long.class).single();
        database.sql("""
                INSERT INTO notification(transition_id, recipient_id)
                SELECT :event, recipient FROM (
                    SELECT reporter_id AS recipient FROM report WHERE incident_id=:id
                    UNION SELECT citizen_id FROM confirmation WHERE incident_id=:id
                ) people ON CONFLICT DO NOTHING
                """).param("event", event).param("id", incident).update();
    }

    private IncidentCard mapCard(ResultSet row, int index) throws SQLException {
        return new IncidentCard(row.getObject("id", UUID.class), row.getObject("asset_id", UUID.class),
                row.getObject("operator_id", UUID.class), row.getObject("team_id", UUID.class), row.getString("asset_name"),
                row.getString("category"), row.getString("fault_code"), row.getString("fault_label"),
                row.getString("zone"), row.getDouble("map_latitude"), row.getDouble("map_longitude"),
                State.valueOf(row.getString("state")), row.getTimestamp("created_at").toInstant(),
                row.getInt("severity_level"), row.getInt("report_count"), row.getInt("confirmation_count"),
                row.getDouble("priority"), new PriorityBreakdown(row.getLong("severity_points"),
                        row.getLong("report_points"), row.getLong("age_points"), row.getLong("zone_points")));
    }

    private static boolean coordinate(Double number, int max) {
        return number != null && Double.isFinite(number) && Math.abs(number) <= max;
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
