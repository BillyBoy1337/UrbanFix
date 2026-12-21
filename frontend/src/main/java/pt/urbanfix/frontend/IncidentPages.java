package pt.urbanfix.frontend;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import feign.FeignException;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.FeignProblems;
import pt.urbanfix.shared.IncidentContracts.*;
import pt.urbanfix.shared.PhotoContracts;

@Controller
class IncidentPages {
    private final IncidentUiClient incidents;
    private final InventoryUiClient inventory;
    private final AssetCatalogClient catalogue;
    private final IdentityUiClient identity;

    IncidentPages(IncidentUiClient incidents, InventoryUiClient inventory, AssetCatalogClient catalogue, IdentityUiClient identity) {
        this.incidents = incidents;
        this.inventory = inventory;
        this.catalogue = catalogue;
        this.identity = identity;
    }

    @GetMapping("/chargers/{id}/report")
    String reportForm(@PathVariable UUID id, @AuthenticationPrincipal SessionUser user, Model model) {
        return form(id, UUID.randomUUID(), user, model);
    }

    @PostMapping("/chargers/{id}/report")
    String report(@PathVariable UUID id, @RequestParam UUID submissionKey, @Valid @ModelAttribute ReportFields fields,
                  BindingResult errors, @RequestParam(name = "photos", required = false) List<MultipartFile> uploads,
                  @AuthenticationPrincipal SessionUser user, Model model, RedirectAttributes redirect) throws IOException {
        model.addAttribute("input", fields);
        if (!id.equals(fields.assetId()) || errors.hasErrors()) {
            model.addAttribute("error", "Check the fault type, notes, severity and location.");
            return form(id, submissionKey, user, model);
        }
        var photos = readUploads(uploads);
        if (photos.isEmpty()) {
            model.addAttribute("error", "Attach one to three JPEG or PNG photos up to 5 MB each.");
            return form(id, submissionKey, user, model);
        }
        try {
            var result = incidents.report(user.authorization(), new Submission(submissionKey, fields, photos));
            redirect.addFlashAttribute("success", "Report submitted.");
            return "redirect:/incidents/" + result.incidentId();
        } catch (FeignException.BadRequest invalid) {
            model.addAttribute("error", FeignProblems.detail(invalid,
                    "Choose a supported fault type and readable JPEG or PNG photos."));
        } catch (FeignException.Conflict changed) {
            model.addAttribute("error", "This submission already has different details. Use a new report to change them.");
        } catch (FeignException | ResponseStatusException unavailable) {
            model.addAttribute("error", "Reporting is temporarily unavailable. Try this submission again.");
        }
        return form(id, submissionKey, user, model);
    }

    @GetMapping("/incidents")
    String list(@AuthenticationPrincipal SessionUser user, @RequestAttribute Profile viewer,
                @RequestParam(required = false) String zone, @RequestParam(required = false) State state,
                @RequestParam(required = false) Severity severity,
                @RequestParam(required = false) CitizenScope scope,
                @RequestParam(required = false) Boolean active,
                @RequestParam(required = false) Double latitude, @RequestParam(required = false) Double longitude,
                @RequestParam(required = false) Integer radius, @RequestParam(defaultValue = "0") int page,
                Model model) {
        String searchZone = zone == null ? viewer.defaultZone() : zone;
        int searchRadius = radius == null ? viewer.searchRadius() : radius;
        boolean activeOnly = state == null && (active == null ? viewer.role() == Role.ASSET_OPERATOR : active);
        boolean ranked = viewer.role() == Role.ASSET_OPERATOR && (activeOnly || (state != null &&
                (state == State.NEW || state == State.VALIDATED || state == State.ASSIGNED || state == State.IN_PROGRESS)));
        model.addAttribute("incidents", incidents.list(user.authorization(), searchZone, state, latitude, longitude,
                searchRadius, activeOnly || ranked, page, severity, null, scope, 24));
        model.addAttribute("zone", searchZone);
        model.addAttribute("state", state);
        model.addAttribute("states", State.values());
        model.addAttribute("severity", severity);
        model.addAttribute("scope", scope);
        model.addAttribute("severities", Severity.values());
        model.addAttribute("latitude", latitude);
        model.addAttribute("longitude", longitude);
        model.addAttribute("radius", searchRadius);
        model.addAttribute("ranked", ranked);
        model.addAttribute("active", activeOnly);
        model.addAttribute("showMap", viewer.showMap());
        return "incidents";
    }

    @GetMapping("/incidents/{id}")
    String details(@PathVariable UUID id, @AuthenticationPrincipal SessionUser user,
                   @RequestAttribute Profile viewer, Model model) {
        var details = incidents.details(user.authorization(), id);
        model.addAttribute("details", details);
        model.addAttribute("incident", details.incident());
        // The demo history importer reserves name-based IDs. Uploads use random photo IDs.
        var demoPhotos = new HashSet<UUID>();
        details.reports().forEach(report -> report.photos().stream().filter(photo -> photo.version() == 5)
                .forEach(demoPhotos::add));
        if (details.resolutionPhoto() != null && details.resolutionPhoto().version() == 5) {
            demoPhotos.add(details.resolutionPhoto());
        }
        model.addAttribute("demoPhotos", demoPhotos);
        model.addAttribute("complaintKey", UUID.randomUUID());
        model.addAttribute("reportDistances", distances(details));
        model.addAttribute("repeatReports", repeats(details));
        if (viewer.role() == Role.ASSET_OPERATOR && details.availableTransitions().contains(State.ASSIGNED)) {
            model.addAttribute("teams", identity.teams(user.authorization()));
        }
        return "incident";
    }

    @PostMapping("/incidents/{id}/confirm")
    String confirm(@PathVariable UUID id, @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        incidents.confirm(user.authorization(), id);
        redirect.addFlashAttribute("success", "Incident confirmed.");
        return "redirect:/incidents/" + id;
    }

    @GetMapping("/media/{id}")
    ResponseEntity<byte[]> media(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean thumbnail,
                                 @AuthenticationPrincipal SessionUser user) {
        return incidents.media(user.authorization(), id, thumbnail);
    }

    private String form(UUID id, UUID key, SessionUser user, Model model) {
        var charger = inventory.charger(id);
        try {
            model.addAttribute("related", incidents.list(user.authorization(), null, null, null, null, 2500,
                    true, 0, null, id, null, 5).items());
        } catch (FeignException | ResponseStatusException unavailable) {
            model.addAttribute("relatedUnavailable", true);
        }
        model.addAttribute("charger", charger);
        model.addAttribute("faults", catalogue.faults(charger.category()));
        model.addAttribute("severities", Severity.values());
        model.addAttribute("submissionKey", key);
        return "report";
    }

    /** Metres between the charger and each reporter position this viewer may see. */
    static Map<UUID, Long> distances(IncidentDetails details) {
        var charger = details.incident();
        var distances = new HashMap<UUID, Long>();
        for (var report : details.reports()) {
            if (report.latitude() == null || report.longitude() == null) continue;
            double latitude = Math.toRadians(report.latitude() - charger.latitude());
            double longitude = Math.toRadians(report.longitude() - charger.longitude());
            double chord = Math.pow(Math.sin(latitude / 2), 2) + Math.cos(Math.toRadians(charger.latitude()))
                    * Math.cos(Math.toRadians(report.latitude())) * Math.pow(Math.sin(longitude / 2), 2);
            distances.put(report.id(), Math.round(12_742_000 * Math.asin(Math.sqrt(Math.min(1, chord)))));
        }
        return distances;
    }

    /** Later reports by a citizen who already has a non-rejected report on this incident. Each one adds priority points. */
    static Set<UUID> repeats(IncidentDetails details) {
        var reporters = new HashSet<UUID>();
        var repeats = new HashSet<UUID>();
        for (var report : details.reports()) {
            if (report.reporterId() != null && report.status() != ReportStatus.REJECTED
                    && !reporters.add(report.reporterId())) {
                repeats.add(report.id());
            }
        }
        return repeats;
    }

    private static List<byte[]> readUploads(List<MultipartFile> uploads) throws IOException {
        if (uploads == null || uploads.isEmpty() || uploads.size() > 3) {
            return List.of();
        }
        var photos = new ArrayList<byte[]>();
        for (var upload : uploads) {
            if (upload.isEmpty() || upload.getSize() > PhotoContracts.MAX_PHOTO_BYTES) {
                return List.of();
            }
            photos.add(upload.getBytes());
        }
        return photos;
    }
}
