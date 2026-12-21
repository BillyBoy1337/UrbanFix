package pt.urbanfix.frontend;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import feign.FeignException;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AssetContracts.ChargerInput;
import pt.urbanfix.shared.AssetContracts.ChargerView;
import pt.urbanfix.shared.AssetContracts.ChargerFilters;

@Controller
class InventoryPages {
    private final InventoryUiClient inventory;
    private final AssetCatalogClient catalog;

    private final IncidentUiClient incidents;

    InventoryPages(InventoryUiClient inventory, AssetCatalogClient catalog, IncidentUiClient incidents) {
        this.inventory = inventory;
        this.catalog = catalog;
        this.incidents = incidents;
    }

    @GetMapping("/chargers")
    String chargers(@RequestAttribute(required = false) Profile viewer,
                    @AuthenticationPrincipal SessionUser user,
                    @RequestParam(required = false) String zone,
                    @RequestParam(required = false) Double latitude,
                    @RequestParam(required = false) Double longitude,
                    @RequestParam(required = false) Integer radius,
                    @RequestParam(defaultValue = "0") int page, @Valid @ModelAttribute("filters") ChargerFilters filters, Model model) {
        String searchZone = zone == null && viewer != null ? viewer.defaultZone() : zone;
        int searchRadius = radius == null ? (viewer == null ? 2500 : viewer.searchRadius()) : radius;
        model.addAttribute("zone", searchZone);
        model.addAttribute("latitude", latitude);
        model.addAttribute("longitude", longitude);
        model.addAttribute("radius", searchRadius);
        model.addAttribute("showMap", viewer == null || viewer.showMap());
        var chargers = inventory.search(searchZone, latitude, longitude, searchRadius, page,
                filters.query(), filters.connector(), filters.minPower(), filters.maxPrice());
        model.addAttribute("chargers", chargers);
        if (user != null && viewer != null && viewer.showMap() && !chargers.items().isEmpty()) {
            try {
                var status = incidents.networkFaults(user.authorization(), chargers.items().stream().map(ChargerView::id).toList());
                model.addAttribute("faultTones", status.entrySet().stream().collect(Collectors.toMap(
                        Map.Entry::getKey, entry -> entry.getValue().name().toLowerCase(Locale.ROOT))));
            } catch (FeignException | ResponseStatusException unavailable) {
                // Preserve station browsing when incident status cannot be retrieved.
            }
        }
        return "chargers";
    }

    @GetMapping("/chargers/{id}")
    String charger(@PathVariable UUID id, @AuthenticationPrincipal SessionUser user, Model model) {
        model.addAttribute("charger", inventory.charger(id));
        if (user != null) {
            try {
                var history = incidents.list(user.authorization(), null, null, null, null, 2500,
                        false, 0, null, id, null, 8);
                model.addAttribute("stationHistory", history);
            } catch (FeignException | ResponseStatusException unavailable) {
                model.addAttribute("stationHistoryUnavailable", true);
            }
        }
        return "charger";
    }

    @GetMapping("/operator/chargers")
    String owned(@AuthenticationPrincipal SessionUser user, @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("chargers", inventory.owned(user.authorization(), page));
        model.addAttribute("categories", catalog.categories());
        return "operator-chargers";
    }

    @PostMapping("/operator/chargers")
    String create(@AuthenticationPrincipal SessionUser user, @Valid @ModelAttribute ChargerInput input,
                  BindingResult errors, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Check the charger details and coordinates.");
        } else {
            inventory.create(user.authorization(), input);
            redirect.addFlashAttribute("success", "Charger registered.");
        }
        return "redirect:/operator/chargers";
    }

    @PostMapping("/operator/chargers/{id}")
    String update(@AuthenticationPrincipal SessionUser user, @PathVariable UUID id,
                  @Valid @ModelAttribute ChargerInput input, BindingResult errors, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Check the charger details and coordinates.");
        } else {
            try {
                inventory.update(user.authorization(), id, input);
                redirect.addFlashAttribute("success", "Charger updated.");
            } catch (FeignException.Forbidden denied) {
                redirect.addFlashAttribute("error", "This charger belongs to a different operator.");
            }
        }
        return "redirect:/operator/chargers";
    }
}
