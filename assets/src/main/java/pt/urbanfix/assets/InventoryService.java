package pt.urbanfix.assets;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.AssetContracts.ChargerInput;
import pt.urbanfix.shared.AssetContracts.ChargerFilters;
import pt.urbanfix.shared.AssetContracts.ChargerView;

@Service
class InventoryService {
    private static final String DISTANCE = "urbanfix_distance_m(latitude, longitude, :latitude, :longitude)";
    private final Chargers chargers;
    private final JdbcClient database;

    InventoryService(Chargers chargers, JdbcClient database) {
        this.chargers = chargers;
        this.database = database;
    }

    @Transactional(readOnly = true)
    long registeredCount() {
        return database.sql("SELECT count(*) FROM charger").query(Long.class).single();
    }

    ApiPage<ChargerView> search(UUID operator, String zone, Double latitude, Double longitude,
                               int radius, int page, int size) {
        return search(operator, zone, latitude, longitude, radius, page, size, new ChargerFilters(null, null, null, null));
    }

    @Transactional(readOnly = true)
    ApiPage<ChargerView> search(UUID operator, String zone, Double latitude, Double longitude,
                               int radius, int page, int size, ChargerFilters criteria) {
        ApiPage.validate(page, size);
        boolean near = latitude != null || longitude != null;
        if (near && (!coordinate(latitude, 90) || !coordinate(longitude, 180) || radius < 100 || radius > 10000)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide valid coordinates and a radius from 100 to 10000 metres.");
        }

        var filters = new StringBuilder(operator == null ? " WHERE active" : " WHERE operator_id = :operator");
        Map<String, Object> parameters = new HashMap<>();
        if (operator != null) {
            parameters.put("operator", operator);
        }
        if (zone != null && !zone.isBlank()) {
            filters.append(" AND lower(zone) = lower(:zone)");
            parameters.put("zone", zone.strip());
        }
        if (criteria.query() != null && !criteria.query().isBlank()) {
            filters.append(" AND position(lower(:query) in lower(name || ' ' || address || ' ' || zone)) > 0");
            parameters.put("query", criteria.query().strip());
        }
        if (criteria.connector() != null && !criteria.connector().isBlank()) {
            filters.append(" AND lower(connector)=lower(:connector)");
            parameters.put("connector", criteria.connector().strip());
        }
        if (criteria.minPower() != null) {
            filters.append(" AND power_kw>=:minPower");
            parameters.put("minPower", criteria.minPower());
        }
        if (criteria.maxPrice() != null) {
            filters.append(" AND price_per_kwh<=:maxPrice");
            parameters.put("maxPrice", criteria.maxPrice());
        }
        if (near) {
            filters.append(" AND ").append(DISTANCE).append(" <= :radius");
            parameters.put("latitude", latitude);
            parameters.put("longitude", longitude);
            parameters.put("radius", radius);
        }

        long total = database.sql("SELECT count(*) FROM charger" + filters).params(parameters).query(Long.class).single();
        var order = near ? DISTANCE + ", name, id" : "name, id";
        var items = database.sql("""
                SELECT id, operator_id, name, address, zone, latitude, longitude, category, connector,
                       power_kw, price_per_kwh, active FROM charger
                """ + filters + " ORDER BY " + order + " LIMIT :limit OFFSET :offset")
                .params(parameters).param("limit", size).param("offset", (long) page * size).query(ChargerView.class).list();
        return new ApiPage<>(items, page, size, total);
    }

    @Transactional(readOnly = true)
    ChargerView active(UUID id) {
        var asset = find(id);
        if (!asset.active) {
            throw missing();
        }
        return asset.view();
    }

    @Transactional
    ChargerView create(UUID operator, ChargerInput input) {
        validateCategory(input.category());
        return chargers.save(new Charger(operator, input)).view();
    }

    @Transactional
    ChargerView update(UUID operator, UUID id, ChargerInput input) {
        var asset = find(id);
        if (!asset.operatorId.equals(operator)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This charger belongs to a different operator.");
        }
        validateCategory(input.category());
        asset.update(input);
        return asset.view();
    }

    private void validateCategory(String category) {
        if (!database.sql("SELECT EXISTS(SELECT 1 FROM asset_category WHERE code = :code)")
                .param("code", category).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select a valid asset category.");
        }
    }

    private Charger find(UUID id) {
        return chargers.findById(id).orElseThrow(InventoryService::missing);
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Charger not found.");
    }

    private static boolean coordinate(Double value, int max) {
        return value != null && Double.isFinite(value) && Math.abs(value) <= max;
    }
}
