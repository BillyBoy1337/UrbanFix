package pt.urbanfix.incidents;

import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class AssetLocationMigrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void upgradePreservesReportedCoordinatesPriorityAndNotifications() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(source).locations("classpath:db/migration").target("6").load().migrate();
        var jdbc = new JdbcTemplate(source);
        UUID incident = UUID.randomUUID();
        UUID citizen = UUID.randomUUID();
        UUID complaint = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO incident(id,asset_id,operator_id,asset_name,category,fault_code,fault_label,zone,
                                     latitude,longitude,state,created_at)
                VALUES(?,?,?,'Migration charger','EV_CHARGER','NOT_CHARGING','Not charging','Centro',10.5,20.5,'NEW',now())
                """, incident, UUID.randomUUID(), UUID.randomUUID());
        jdbc.update("""
                INSERT INTO report(id,incident_id,reporter_id,asset_id,submission_key,fingerprint,batch_id,comment,
                                   severity,status,latitude,longitude,created_at)
                VALUES(?,?,?,?,?,'fingerprint',?,'Existing report','HIGH','PENDING',10.5,20.5,now())
                """, UUID.randomUUID(), incident, citizen, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        long transition = jdbc.queryForObject("""
                INSERT INTO incident_transition(incident_id,actor_id,next_state,reason,occurred_at)
                VALUES(?,?,'NEW','First report received',now()) RETURNING id
                """, Long.class, incident, citizen);
        jdbc.update("INSERT INTO notification(transition_id,recipient_id) VALUES(?,?)", transition, citizen);
        jdbc.update("INSERT INTO complaint(id,incident_id,citizen_id,reason,idempotency_key) VALUES(?,?,?,'Existing complaint',?)",
                complaint, incident, citizen, UUID.randomUUID());
        String unchanged = "SELECT id,latitude,longitude,state,report_count,severity_level,priority FROM incident_summary";
        var before = jdbc.queryForMap(unchanged);
        var notifications = jdbc.queryForList("SELECT id,transition_id,recipient_id,read_at FROM notification");

        Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();

        assertThat(jdbc.queryForMap(unchanged)).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT id,transition_id,recipient_id,read_at FROM notification")).isEqualTo(notifications);
        assertThat(jdbc.queryForMap("SELECT map_latitude,map_longitude,asset_latitude FROM incident_summary"))
                .containsEntry("map_latitude", 10.5).containsEntry("map_longitude", 20.5)
                .containsEntry("asset_latitude", null);
        assertThat(jdbc.update("INSERT INTO notification(complaint_id,recipient_id) VALUES(?,?)", complaint, citizen)).isEqualTo(1);
        for (String invalid : List.of("UPDATE incident SET asset_latitude=39.8",
                "INSERT INTO notification(recipient_id) VALUES(gen_random_uuid())")) {
            assertThatThrownBy(() -> jdbc.update(invalid)).isInstanceOf(DataIntegrityViolationException.class);
        }
    }
}
