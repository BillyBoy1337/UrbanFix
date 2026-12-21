package pt.urbanfix.shared;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class AssetContracts {
    private AssetContracts() {}

    public record Category(String code, String label) {}
    public record FaultType(String code, String label) {}
    public record CatalogEntry(@NotBlank @Size(max = 100) String label) {}

    public record ChargerFilters(@Size(max = 100) String query, @Size(max = 40) String connector,
                                 @DecimalMin("1") @DecimalMax("1000") BigDecimal minPower,
                                 @DecimalMin("0") @DecimalMax("20") BigDecimal maxPrice) {}

    public record ChargerInput(
            @NotBlank @Size(max = 100) String name,
            @NotBlank @Size(max = 240) String address,
            @NotBlank @Size(max = 40) String zone,
            @NotNull @DecimalMin("-90") @DecimalMax("90") BigDecimal latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") BigDecimal longitude,
            @NotBlank @Size(max = 32) @Pattern(regexp = "[A-Z0-9_]+") String category,
            @NotBlank @Size(max = 40) String connector,
            @NotNull @DecimalMin("1") @DecimalMax("1000") BigDecimal powerKw,
            @NotNull @DecimalMin("0") @DecimalMax("20") BigDecimal pricePerKwh,
            boolean active) {}

    public record ChargerView(UUID id, UUID operatorId, String name, String address, String zone,
                              double latitude, double longitude, String category, String connector,
                              BigDecimal powerKw, BigDecimal pricePerKwh, boolean active) {}
}
