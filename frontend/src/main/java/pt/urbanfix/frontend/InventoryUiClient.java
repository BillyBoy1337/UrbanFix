package pt.urbanfix.frontend;

import java.util.UUID;
import java.math.BigDecimal;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.AssetContracts.ChargerInput;
import pt.urbanfix.shared.AssetContracts.ChargerView;

@FeignClient(name = "assets", contextId = "inventoryUi", fallbackFactory = FrontendFallbackFactories.Inventory.class)
interface InventoryUiClient {
    @GetMapping("/api/assets")
    ApiPage<ChargerView> search(@RequestParam(required = false) String zone,
                                @RequestParam(required = false) Double latitude,
                                @RequestParam(required = false) Double longitude,
                                @RequestParam int radius, @RequestParam int page,
                                @RequestParam(required = false) String query,
                                @RequestParam(required = false) String connector,
                                @RequestParam(required = false) BigDecimal minPower,
                                @RequestParam(required = false) BigDecimal maxPrice);

    @GetMapping("/api/assets/{id}")
    ChargerView charger(@PathVariable UUID id);

    @GetMapping("/api/assets/registered-count")
    long registeredCount(@RequestHeader("Authorization") String authorization);

    @GetMapping("/api/assets/owned")
    ApiPage<ChargerView> owned(@RequestHeader("Authorization") String authorization, @RequestParam int page);

    @PostMapping("/api/assets")
    ChargerView create(@RequestHeader("Authorization") String authorization, @RequestBody ChargerInput input);

    @PutMapping("/api/assets/{id}")
    ChargerView update(@RequestHeader("Authorization") String authorization, @PathVariable UUID id,
                       @RequestBody ChargerInput input);
}
