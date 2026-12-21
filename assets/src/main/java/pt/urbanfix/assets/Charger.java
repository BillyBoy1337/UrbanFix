package pt.urbanfix.assets;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import pt.urbanfix.shared.AssetContracts.ChargerInput;
import pt.urbanfix.shared.AssetContracts.ChargerView;

@Entity
@Table(name = "charger")
class Charger {
    @Id UUID id;
    @Version long rowVersion;
    UUID operatorId;
    String name;
    String address;
    String zone;
    double latitude;
    double longitude;
    String category;
    String connector;
    BigDecimal powerKw;
    BigDecimal pricePerKwh;
    boolean active;

    protected Charger() {}

    Charger(UUID operatorId, ChargerInput input) {
        this.id = UUID.randomUUID();
        this.operatorId = operatorId;
        update(input);
    }

    void update(ChargerInput input) {
        name = input.name().strip();
        address = input.address().strip();
        zone = input.zone().strip();
        latitude = input.latitude().doubleValue();
        longitude = input.longitude().doubleValue();
        category = input.category();
        connector = input.connector().strip();
        powerKw = input.powerKw().setScale(2, java.math.RoundingMode.HALF_UP);
        pricePerKwh = input.pricePerKwh().setScale(2, java.math.RoundingMode.HALF_UP);
        active = input.active();
    }

    ChargerView view() {
        return new ChargerView(id, operatorId, name, address, zone, latitude, longitude,
                category, connector, powerKw, pricePerKwh, active);
    }
}
