package pt.urbanfix.assets;

import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.Actor;
import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.AssetContracts.ChargerInput;
import pt.urbanfix.shared.AssetContracts.ChargerFilters;
import pt.urbanfix.shared.AssetContracts.ChargerView;

@RestController
@RequestMapping("/api/assets")
class InventoryController {
    private final InventoryService inventory;

    InventoryController(InventoryService inventory) {
        this.inventory = inventory;
    }

    @GetMapping
    ApiPage<ChargerView> list(@RequestParam(required = false) String zone,
                             @RequestParam(required = false) Double latitude,
                             @RequestParam(required = false) Double longitude,
                             @RequestParam(defaultValue = "2500") int radius,
                             @RequestParam(defaultValue = "0") int page,
                             @RequestParam(defaultValue = "24") int size,
                             @Valid @ModelAttribute ChargerFilters filters) {
        return inventory.search(null, zone, latitude, longitude, radius, page, size, filters);
    }

    @GetMapping("/{id}")
    ChargerView publicAsset(@PathVariable UUID id) {
        return inventory.active(id);
    }

    @GetMapping("/registered-count")
    long registeredCount(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        Actor.require(principal, Role.ADMIN);
        return inventory.registeredCount();
    }

    @GetMapping("/owned")
    ApiPage<ChargerView> owned(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                              @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "24") int size) {
        return inventory.search(Actor.require(principal, Role.ASSET_OPERATOR).id(), null, null, null, 0, page, size);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ChargerView create(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                       @Valid @RequestBody ChargerInput input) {
        return inventory.create(Actor.require(principal, Role.ASSET_OPERATOR).id(), input);
    }

    @PutMapping("/{id}")
    ChargerView update(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                       @PathVariable UUID id, @Valid @RequestBody ChargerInput input) {
        return inventory.update(Actor.require(principal, Role.ASSET_OPERATOR).id(), id, input);
    }
}
