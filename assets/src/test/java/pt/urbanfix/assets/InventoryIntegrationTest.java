package pt.urbanfix.assets;

import java.math.BigDecimal;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import pt.urbanfix.shared.AssetContracts.ChargerInput;
import pt.urbanfix.shared.AssetContracts.ChargerFilters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(properties = {"eureka.client.enabled=false", "urbanfix.demo.enabled=true"})
class InventoryIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired
    private InventoryService inventory;

    @Autowired private DataSource source;
    @Autowired private JdbcClient database;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void postgresSearchAppliesRadiusZoneAndPagination() {
        var nearby = inventory.search(null, "Centro", 39.82301, -7.49143, 150, 0, 1);
        assertThat(nearby.total()).isEqualTo(2);
        assertThat(nearby.items()).hasSize(1);
        assertThat(nearby.items().getFirst().name()).isEqualTo("Praça da Devesa");
        assertThat(nearby.hasNext()).isTrue();
    }

    @Test
    void publicFiltersCombineBeforePagination() {
        var filters = new ChargerFilters("camões", "ccs combo 2", BigDecimal.valueOf(50), new BigDecimal("0.42"));
        var found = inventory.search(null, "Centro", null, null, 2500, 0, 1, filters);

        assertThat(found.total()).isEqualTo(1);
        assertThat(found.items().getFirst().name()).isEqualTo("Praça da Devesa Express");
        assertThat(found.hasNext()).isFalse();
    }

    @Test
    void onlyOwnerCanDeactivateAnAssetAndDeactivatedAssetsAreUnavailable() {
        var owner = UUID.randomUUID();
        var charger = inventory.create(owner, charger(true));
        assertThatThrownBy(() -> inventory.update(UUID.randomUUID(), charger.id(), charger(false)))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode().value()).isEqualTo(403));
        assertThat(inventory.update(owner, charger.id(), charger(false)).active()).isFalse();
        assertThatThrownBy(() -> inventory.active(charger.id()))
                .isInstanceOfSatisfying(ResponseStatusException.class, error ->
                        assertThat(error.getStatusCode().value()).isEqualTo(404));
    }

    @Test
    @Transactional
    void expandedDemoAddsThirtyChargersAndPreservesEditedRows() throws Exception {
        var expanded = new MockEnvironment().withProperty("urbanfix.demo.expanded", "true");
        var runner = new DemoInventory().seedChargers(source, expanded);
        runner.run(null);
        var id = UUID.fromString("20000000-0000-4000-8000-000000000101");
        database.sql("UPDATE charger SET price_per_kwh=0.49 WHERE id=:id").param("id", id).update();
        runner.run(null);

        assertThat(inventory.active(id).pricePerKwh()).isEqualByComparingTo("0.49");
        assertThat(database.sql("""
                SELECT count(*) FROM charger WHERE id BETWEEN
                '20000000-0000-4000-8000-000000000101' AND '20000000-0000-4000-8000-000000000130'
                """).query(Long.class).single()).isEqualTo(30);
    }

    private static ChargerInput charger(boolean active) {
        return new ChargerInput("Test charger", "Avenida do Empresário", "Sul", new BigDecimal("39.8141"),
                new BigDecimal("-7.5012"), "EV_CHARGER", "Type 2", BigDecimal.valueOf(22),
                new BigDecimal("0.30"), active);
    }
}
