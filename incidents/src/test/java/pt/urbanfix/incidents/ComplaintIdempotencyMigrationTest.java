package pt.urbanfix.incidents;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class ComplaintIdempotencyMigrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Test
    void migrationBackfillsExistingComplaintsAndScopesUniquenessToEachCitizen() {
        var dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion("2")).load().migrate();
        var jdbc = new JdbcTemplate(dataSource);
        UUID incident = UUID.randomUUID();
        UUID asset = UUID.randomUUID();
        UUID citizen = UUID.randomUUID();
        UUID report = UUID.randomUUID();
        UUID complaint = UUID.randomUUID();
        UUID submission = UUID.randomUUID();
        UUID batch = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO incident(id,asset_id,operator_id,asset_name,category,fault_code,fault_label,zone,
                                     latitude,longitude,state,created_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,now())
                """, incident, asset, UUID.randomUUID(), "Migration charger", "EV_CHARGER", "NOT_CHARGING",
                "Not charging", "Centro", 39.823, -7.49143, "NEW");
        jdbc.update("""
                INSERT INTO report(id,incident_id,reporter_id,asset_id,submission_key,fingerprint,batch_id,comment,
                                   severity,status,latitude,longitude,created_at)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?,now())
                """, report, incident, citizen, asset, submission, "fingerprint", batch,
                "Existing report", "MEDIUM", "PENDING", 39.823, -7.49143);
        jdbc.update("INSERT INTO complaint(id,incident_id,report_id,citizen_id,reason) VALUES(?,?,?,?,?)",
                complaint, incident, report, citizen, "Existing complaint");

        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        UUID backfilledKey = jdbc.queryForObject("SELECT idempotency_key FROM complaint WHERE id=?", UUID.class, complaint);
        assertThat(backfilledKey).isNotNull();
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO complaint(id,incident_id,report_id,citizen_id,reason,idempotency_key)
                VALUES(?,?,?,?,?,?)
                """, UUID.randomUUID(), incident, null, citizen, "Duplicate", backfilledKey))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.update("""
                INSERT INTO complaint(id,incident_id,report_id,citizen_id,reason,idempotency_key)
                VALUES(?,?,?,?,?,?)
                """, UUID.randomUUID(), incident, null, UUID.randomUUID(), "Another citizen", backfilledKey)).isEqualTo(1);
    }
}
