package pt.urbanfix.incidents;

import java.util.ArrayList;
import java.util.List;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class IncidentPriorityMetrics {
    private final JdbcClient database;
    private final MeterRegistry registry;
    private List<Meter.Id> previousMeters = List.of();

    IncidentPriorityMetrics(JdbcClient database, MeterRegistry registry) {
        this.database = database;
        this.registry = registry;
        refresh();
    }

    @Scheduled(fixedDelayString = "${urbanfix.metrics.refresh-interval:30000}")
    synchronized void refresh() {
        var rankings = database.sql("""
                SELECT id::text AS incident_id, state, zone, priority
                FROM business_incident_summary
                WHERE state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS')
                ORDER BY priority DESC, created_at, id LIMIT 100
                """).query((row, index) -> new PriorityRow(row.getString("incident_id"),
                row.getString("state"), row.getString("zone"), row.getDouble("priority"))).list();
        var states = database.sql("SELECT state, count(*) AS total FROM business_incident_summary GROUP BY state")
                .query((row, index) -> new StateCount(row.getString("state"), row.getLong("total"))).list();
        double meanResolutionHours = database.sql("""
                SELECT coalesce(avg(extract(epoch FROM resolved_at-created_at)/3600),0)::double precision
                FROM business_incident_summary WHERE resolved_at IS NOT NULL
                """).query(Double.class).single();
        long active = database.sql("""
                SELECT count(*) FROM business_incident_summary
                WHERE state IN ('NEW','VALIDATED','ASSIGNED','IN_PROGRESS')
                """).query(Long.class).single();

        previousMeters.forEach(registry::remove);
        var current = new ArrayList<Meter.Id>();
        for (var ranking : rankings) {
            current.add(Gauge.builder("urbanfix_incident_priority", ranking, PriorityRow::priority)
                    .strongReference(true)
                    .tag("incident", ranking.incident())
                    .tag("state", ranking.state())
                    .tag("zone", ranking.zone())
                    .register(registry).getId());
        }
        for (var state : states) {
            current.add(Gauge.builder("urbanfix_incidents_by_state", state, StateCount::total)
                    .strongReference(true)
                    .tag("state", state.state())
                    .register(registry).getId());
        }
        current.add(Gauge.builder("urbanfix_mean_resolution_hours", () -> meanResolutionHours)
                .register(registry).getId());
        current.add(Gauge.builder("urbanfix_active_incidents", () -> active).register(registry).getId());
        previousMeters = List.copyOf(current);
    }

    private record PriorityRow(String incident, String state, String zone, double priority) {}
    private record StateCount(String state, long total) {}
}
