package pt.urbanfix.incidents;

import java.util.UUID;

import feign.FeignException;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Records the charger position for incidents created before that position was stored. Reported coordinates are never changed. */
@Component
class AssetLocationBackfill {
    private final JdbcClient database;
    private final ReportingClients.Assets assets;

    AssetLocationBackfill(JdbcClient database, ReportingClients.Assets assets) {
        this.database = database;
        this.assets = assets;
    }

    @Scheduled(initialDelayString = "${urbanfix.asset-locations.initial-delay:PT30S}",
            fixedDelayString = "${urbanfix.asset-locations.retry-delay:PT10M}")
    void fill() {
        var missing = database.sql("SELECT DISTINCT asset_id FROM incident WHERE asset_latitude IS NULL")
                .query(UUID.class).list();
        int updated = 0;
        for (UUID asset : missing) {
            try {
                var charger = assets.charger(asset);
                updated += database.sql("""
                        UPDATE incident SET asset_latitude=:lat, asset_longitude=:lon
                        WHERE asset_id=:asset AND asset_latitude IS NULL
                        """).param("lat", charger.latitude()).param("lon", charger.longitude())
                        .param("asset", asset).update();
            } catch (FeignException.NotFound inactive) {
                // Inactive chargers are not served by Assets. These incidents keep using the reported coordinates.
            } catch (FeignException | ResponseStatusException unavailable) {
                LoggerFactory.getLogger(AssetLocationBackfill.class)
                        .warn("Charger positions could not be read. The remaining incidents will be retried.");
                break;
            }
        }
        if (updated > 0) {
            LoggerFactory.getLogger(AssetLocationBackfill.class)
                    .info("Recorded the charger position for {} existing incidents.", updated);
        }
    }
}
