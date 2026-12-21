package pt.urbanfix.incidents;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.Actor;
import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.IncidentContracts.*;
import pt.urbanfix.shared.InternalAccess;

import static pt.urbanfix.shared.PhotoContracts.INTERNAL_HEADER;

@RestController
class ReportingController {
    private final ReportSubmission submission;
    private final IncidentReadService reader;
    private final IncidentQuery queries;
    private final InternalAccess internal;

    ReportingController(ReportSubmission submission, IncidentReadService reader, IncidentQuery queries, InternalAccess internal) {
        this.submission = submission;
        this.reader = reader;
        this.queries = queries;
        this.internal = internal;
    }

    @PostMapping("/api/incidents/reports")
    @ResponseStatus(HttpStatus.CREATED)
    ReportReceipt report(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                         @Valid @RequestBody Submission input) {
        return submission.submit(Actor.require(principal, Role.CITIZEN).id(), input);
    }

    @GetMapping("/api/incidents")
    ApiPage<IncidentCard> list(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                               @RequestParam(required = false) String zone, @RequestParam(required = false) State state,
                               @RequestParam(required = false) Severity severity,
                               @RequestParam(required = false) UUID asset,
                               @RequestParam(required = false) CitizenScope scope,
                               @RequestParam(required = false) Double latitude, @RequestParam(required = false) Double longitude,
                               @RequestParam(defaultValue = "2500") int radius,
                               @RequestParam(defaultValue = "false") boolean priority,
                               @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "24") int size) {
        var actor = Actor.require(principal, Role.values());
        return queries.list(actor, zone, state, latitude, longitude, radius, priority, page, size, severity, asset, scope);
    }

    @GetMapping("/api/incidents/network-faults")
    Map<UUID, ChargerFaultStatus> networkFaults(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                                                @RequestParam List<UUID> assets) {
        Actor.require(principal, Role.values());
        if (assets.isEmpty() || assets.size() > 24) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select one to 24 chargers.");
        }
        return queries.publicFaultStatuses(assets);
    }

    @GetMapping("/api/incidents/{id}")
    IncidentDetails details(@PathVariable UUID id, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        return reader.details(id, Actor.require(principal, Role.values()));
    }

    @PutMapping("/api/incidents/{id}/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirm(@PathVariable UUID id, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        reader.confirm(id, Actor.require(principal, Role.CITIZEN));
    }

    @GetMapping("/api/incidents/media/{id}")
    ResponseEntity<byte[]> media(@PathVariable UUID id, @RequestParam(defaultValue = "false") boolean thumbnail,
                                 @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        return reader.photo(id, Actor.require(principal, Role.values()), thumbnail);
    }

    @GetMapping("/internal/incidents/photo-batches/{id}")
    boolean referenced(@PathVariable UUID id, @RequestHeader(value = INTERNAL_HEADER, required = false) String credential) {
        internal.require(credential);
        return reader.hasPhotoBatch(id);
    }
}
