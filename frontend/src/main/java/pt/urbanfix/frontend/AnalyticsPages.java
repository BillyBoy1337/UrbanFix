package pt.urbanfix.frontend;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import feign.FeignException;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.WorkflowContracts.AnalyticsFilter;

@Controller
class AnalyticsPages {
    private final IncidentUiClient incidents;
    private final InventoryUiClient inventory;

    AnalyticsPages(IncidentUiClient incidents, InventoryUiClient inventory) {
        this.incidents = incidents;
        this.inventory = inventory;
    }

    @GetMapping("/admin/analytics")
    String dashboard(@AuthenticationPrincipal SessionUser user, @Valid @ModelAttribute("filter") AnalyticsFilter filter,
                     Model model) {
        var data = incidents.dashboard(user.authorization(), filter);
        model.addAttribute("analytics", data);
        model.addAttribute("showMap", !data.heat().isEmpty());
        model.addAttribute("links", new Links(filter));
        model.addAttribute("days", List.of(7, 30, 90, filter.days()).stream().distinct().sorted().toList());
        model.addAttribute("states", State.values());
        model.addAttribute("severities", List.of("No eligible severity", "Low", "Medium", "High"));
        model.addAttribute("resolution", duration(data.totals().resolutionSeconds()));
        try {
            model.addAttribute("chargerCount", inventory.registeredCount(user.authorization()));
        } catch (ResponseStatusException failure) {
            if (!failure.getStatusCode().is5xxServerError()) throw failure;
            model.addAttribute("chargerCount", "Unavailable");
        } catch (FeignException failure) {
            if (failure.status() >= 400 && failure.status() < 500) throw failure;
            model.addAttribute("chargerCount", "Unavailable");
        }
        return "analytics";
    }

    private String duration(Double seconds) {
        if (seconds == null) return "No recorded resolutions";
        if (seconds > 0 && seconds < 1) return "<1 sec";
        if (seconds < 60) return "%.1f sec".formatted(seconds);
        if (seconds < 3600) return "%.1f min".formatted(seconds / 60);
        return "%.1f hr".formatted(seconds / 3600);
    }

    public record Links(AnalyticsFilter filter) {
        public String apply(String field, Object selection) {
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("days", filter.days());
            parameters.put("state", filter.state());
            parameters.put("severityLevel", filter.severityLevel());
            parameters.put("zone", filter.zone());
            parameters.put("category", filter.category());
            parameters.put("fault", filter.fault());
            parameters.put("charger", filter.charger());
            parameters.put("subset", filter.subset());

            if ("state".equals(field)) parameters.remove("subset");
            parameters.put(field, selection);
            var uri = UriComponentsBuilder.fromPath("/admin/analytics").fragment("matching-incidents");
            parameters.forEach((key, value) -> {
                if (value != null && !value.toString().isBlank()) uri.queryParam(key, "{" + key + "}");
            });
            return uri.encode().buildAndExpand(parameters).toUriString();
        }
    }
}
