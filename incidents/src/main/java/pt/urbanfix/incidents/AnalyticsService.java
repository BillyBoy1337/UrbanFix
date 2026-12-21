package pt.urbanfix.incidents;

import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import pt.urbanfix.shared.WorkflowContracts.*;

@Service
class AnalyticsService {
    private final JdbcClient database;

    AnalyticsService(JdbcClient database) {
        this.database = database;
    }

    Statistics statistics() {
        double average = database.sql("""
                SELECT coalesce(avg(extract(epoch FROM resolved_at-created_at) / 3600),0)::double precision
                FROM business_incident_summary WHERE resolved_at IS NOT NULL
                """).query(Double.class).single();
        var spots = database.sql("""
                SELECT round(map_latitude::numeric,3)::double precision AS latitude,
                       round(map_longitude::numeric,3)::double precision AS longitude, count(*)::integer AS count
                FROM incident_summary WHERE NOT hidden AND state <> 'REJECTED' GROUP BY 1,2
                ORDER BY count DESC, latitude, longitude LIMIT 250
                """).query(HeatPoint.class).list();
        var weekly = database.sql("""
                SELECT to_char(date_trunc('week', created_at AT TIME ZONE 'Europe/Lisbon'), 'YYYY-MM-DD') AS label,
                       count(*) AS value FROM business_incident_summary
                WHERE created_at >= now() - interval '90 days'
                GROUP BY 1 ORDER BY 1
                """).query(Count.class).list();
        return new Statistics(counts("state"), counts("category"), counts("zone"), average, spots,
                repeatIncidents("fault_label"), repeatIncidents("asset_name"), weekly);
    }

    private static final String COHORT = """
            WITH bounds AS (
                SELECT (now() AT TIME ZONE 'Europe/Lisbon')::date AS today
            ), cohort AS (
                SELECT i.*, i.state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS') AS active
                FROM incident_summary i CROSS JOIN bounds b
                WHERE NOT i.hidden
                  AND i.created_at >= ((b.today - (:days - 1))::timestamp AT TIME ZONE 'Europe/Lisbon')
                  AND i.created_at < ((b.today + 1)::timestamp AT TIME ZONE 'Europe/Lisbon')
                  AND (:state = '' OR i.state = :state)
                  AND (:severity = -1 OR i.severity_level = :severity)
                  AND (:zone = '' OR lower(i.zone) = lower(:zone))
                  AND (:category = '' OR i.category = :category)
                  AND (:fault = '' OR i.fault_label = :fault)
                  AND (:charger = '' OR i.asset_name = :charger)
                  AND ((:fault = '' AND :charger = '') OR i.state <> 'REJECTED')
                  AND (:subset = '' OR i.state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS'))
                  AND (:subset <> 'HIGH_SEVERITY_ACTIVE' OR i.severity_level = 3)
            )
            """;

    @org.springframework.transaction.annotation.Transactional(readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    AnalyticsDashboard dashboard(AnalyticsFilter filter) {
        var totals = filtered(filter, """
                SELECT count(*) AS total, count(*) FILTER (WHERE active) AS active,
                       count(*) FILTER (WHERE state = 'RESOLVED') AS resolved,
                       count(*) FILTER (WHERE state = 'CLOSED') AS closed,
                       count(*) FILTER (WHERE active AND severity_level = 3) AS high_severity_active,
                       avg(extract(epoch FROM resolved_at-created_at)) FILTER
                           (WHERE state IN ('RESOLVED','CLOSED'))::double precision AS resolution_seconds
                FROM cohort
                """).query(AnalyticsTotals.class).single();
        var trend = filtered(filter, """
                , events AS (
                    SELECT created_at AS event_at, 'reported' AS kind FROM cohort
                    UNION ALL
                    SELECT resolved_at, 'resolved' FROM cohort WHERE resolved_at IS NOT NULL
                    UNION ALL
                    SELECT t.occurred_at, lower(t.next_state) FROM cohort i
                    JOIN incident_transition t ON t.incident_id = i.id AND t.next_state IN ('CLOSED','REJECTED')
                ), daily AS (
                    SELECT (event_at AT TIME ZONE 'Europe/Lisbon')::date AS day,
                           count(*) FILTER (WHERE kind = 'reported') AS reported,
                           count(*) FILTER (WHERE kind = 'resolved') AS resolved,
                           count(*) FILTER (WHERE kind = 'closed') AS closed,
                           sum(CASE kind WHEN 'reported' THEN 1 WHEN 'closed' THEN 0 ELSE -1 END) AS change
                    FROM events GROUP BY 1
                )
                SELECT b.today - n AS day, coalesce(d.reported,0) AS reported,
                       coalesce(d.resolved,0) AS resolved, coalesce(d.closed,0) AS closed,
                       sum(coalesce(d.change,0)) OVER (ORDER BY b.today - n)::bigint AS outstanding
                FROM bounds b CROSS JOIN generate_series(0,:days - 1) n
                LEFT JOIN daily d ON d.day = b.today - n ORDER BY day
                """).query(IncidentDay.class).list();
        var heat = filtered(filter, """
                SELECT round(map_latitude::numeric,3)::double precision AS latitude,
                       round(map_longitude::numeric,3)::double precision AS longitude, count(*)::integer AS count
                FROM cohort WHERE state <> 'REJECTED' GROUP BY 1,2
                ORDER BY count DESC, latitude, longitude LIMIT 250
                """).query(HeatPoint.class).list();
        var records = filtered(filter, """
                SELECT id, asset_name, fault_label, zone, state, severity_level, priority FROM cohort
                ORDER BY (CASE WHEN active THEN priority END) DESC NULLS LAST, created_at DESC, id
                LIMIT 12 OFFSET :offset
                """).param("offset", 12L * filter.page()).query(AnalyticsIncident.class).list();
        record Bucket(String dimension, String label, long value) {}
        var buckets = filtered(filter, """
                SELECT dimension, label, count(*) AS value FROM cohort
                CROSS JOIN LATERAL (VALUES ('state',state), ('severity',severity_level::text),
                    ('zone',zone), ('category',category), ('fault',fault_label), ('charger',asset_name))
                    AS facets(dimension,label)
                WHERE state <> 'REJECTED' OR dimension NOT IN ('fault','charger')
                GROUP BY dimension,label ORDER BY value DESC, label
                """).query(Bucket.class).list();
        java.util.function.Function<String, List<Count>> groups = dimension -> buckets.stream()
                .filter(bucket -> bucket.dimension().equals(dimension))
                .map(bucket -> new Count(bucket.label(), bucket.value())).toList();
        var flags = database.sql("SELECT count(*) FROM abuse_flag WHERE status = 'OPEN'").query(Long.class).single();
        return new AnalyticsDashboard(totals, groups.apply("state"), groups.apply("severity"), groups.apply("zone"),
                groups.apply("category"), groups.apply("fault").stream().filter(bucket -> bucket.value() > 1).limit(8).toList(),
                groups.apply("charger").stream().filter(bucket -> bucket.value() > 1).limit(8).toList(),
                trend, heat, records, flags);
    }

    private JdbcClient.StatementSpec filtered(AnalyticsFilter filter, String sql) {
        return database.sql(COHORT + sql).param("days", filter.days())
                .param("state", filter.state() == null ? "" : filter.state().name())
                .param("severity", filter.severityLevel() == null ? -1 : filter.severityLevel())
                .param("zone", filter.zone() == null ? "" : filter.zone().strip())
                .param("category", filter.category() == null ? "" : filter.category())
                .param("fault", filter.fault() == null ? "" : filter.fault())
                .param("charger", filter.charger() == null ? "" : filter.charger())
                .param("subset", filter.subset() == null ? "" : filter.subset().name());
    }

    PriorityWeights weights() {
        return database.sql("SELECT severity,reports,age_per_day FROM priority_setting WHERE singleton")
                .query(PriorityWeights.class).single();
    }

    List<PriorityPreview> preview(PriorityWeights settings) {
        return database.sql("""
                WITH candidates AS (
                    SELECT i.id AS incident_id, i.asset_name, i.fault_label, i.zone, i.created_at,
                           i.priority::bigint AS current_score,
                           (points.severity + points.reports + points.age + points.zone)::bigint AS proposed_score
                    FROM incident_summary i
                    LEFT JOIN priority_zone z ON z.zone=lower(i.zone)
                    CROSS JOIN LATERAL urbanfix_priority_points(i.severity_level, i.report_count, i.created_at,
                                                                :severity, :reports, :days, coalesce(z.weight,0)) points
                    WHERE NOT i.hidden AND i.state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS')
                )
                SELECT incident_id, asset_name, fault_label, zone, current_score, proposed_score,
                       row_number() OVER (ORDER BY current_score DESC, created_at, incident_id) AS current_rank,
                       row_number() OVER (ORDER BY proposed_score DESC, created_at, incident_id) AS proposed_rank
                FROM candidates ORDER BY proposed_rank
                LIMIT 12
                """).param("severity", settings.severity()).param("reports", settings.reports())
                .param("days", settings.agePerDay()).query(PriorityPreview.class).list();
    }

    List<ZoneWeight> zones() {
        return database.sql("SELECT zone,weight FROM priority_zone ORDER BY zone").query(ZoneWeight.class).list();
    }

    void update(PriorityWeights weights) {
        database.sql("UPDATE priority_setting SET severity=:severity,reports=:reports,age_per_day=:age")
                .param("severity", weights.severity()).param("reports", weights.reports())
                .param("age", weights.agePerDay()).update();
    }

    void update(ZoneWeight zone) {
        database.sql("""
                INSERT INTO priority_zone(zone,weight) VALUES(:zone,:weight)
                ON CONFLICT (zone) DO UPDATE SET weight=EXCLUDED.weight
                """).param("zone", zone.zone().strip().toLowerCase(Locale.ROOT)).param("weight", zone.weight()).update();
    }

    private List<Count> repeatIncidents(String trustedColumn) {
        return database.sql("SELECT " + trustedColumn + " AS label,count(*) AS value FROM business_incident_summary"
                        + " WHERE state <> 'REJECTED' GROUP BY 1 HAVING count(*) > 1 ORDER BY 2 DESC, 1 LIMIT 6")
                .query(Count.class).list();
    }

    private List<Count> counts(String trustedColumn) {
        return database.sql("SELECT " + trustedColumn + " AS label,count(*) AS value FROM business_incident_summary"
                        + " GROUP BY 1 ORDER BY 2 DESC, 1").query(Count.class).list();
    }
}
