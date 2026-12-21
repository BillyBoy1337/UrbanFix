package pt.urbanfix.frontend;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.IncidentContracts.*;
import pt.urbanfix.shared.WorkflowContracts.*;

@FeignClient(name = "incidents", contextId = "incidentUi", fallbackFactory = FrontendFallbackFactories.Incidents.class)
interface IncidentUiClient {
    @PostMapping("/api/incidents/reports")
    ReportReceipt report(@RequestHeader("Authorization") String authorization, @RequestBody Submission submission);

    @GetMapping("/api/incidents")
    ApiPage<IncidentCard> list(@RequestHeader("Authorization") String authorization,
                               @RequestParam(required = false) String zone, @RequestParam(required = false) State state,
                               @RequestParam(required = false) Double latitude,
                               @RequestParam(required = false) Double longitude,
                               @RequestParam int radius, @RequestParam boolean priority, @RequestParam int page,
                               @RequestParam(required = false) Severity severity, @RequestParam(required = false) UUID asset,
                               @RequestParam(required = false) CitizenScope scope, @RequestParam int size);

    @GetMapping("/api/incidents/network-faults")
    Map<UUID, ChargerFaultStatus> networkFaults(@RequestHeader("Authorization") String authorization,
                                                @RequestParam List<UUID> assets);

    @GetMapping("/api/incidents/{id}")
    IncidentDetails details(@RequestHeader("Authorization") String authorization, @PathVariable UUID id);

    @PutMapping("/api/incidents/{id}/confirm")
    void confirm(@RequestHeader("Authorization") String authorization, @PathVariable UUID id);

    @GetMapping("/api/incidents/media/{id}")
    ResponseEntity<byte[]> media(@RequestHeader("Authorization") String authorization, @PathVariable UUID id,
                                 @RequestParam boolean thumbnail);

    @PutMapping("/api/incidents/{id}/state")
    void change(@RequestHeader("Authorization") String authorization, @PathVariable UUID id, @RequestBody Change input);

    @PutMapping("/api/incidents/{id}/reports/{report}/decision")
    void moderate(@RequestHeader("Authorization") String authorization, @PathVariable UUID id, @PathVariable UUID report,
                  @RequestBody ReportDecision decision);

    @PostMapping("/api/incidents/{id}/reports/{report}/abuse-flags")
    UUID flagAbusiveReporter(@RequestHeader("Authorization") String authorization, @PathVariable UUID id,
                             @PathVariable UUID report, @RequestBody AbuseFlagInput input);

    @GetMapping("/api/incidents/abuse-flags")
    ApiPage<AbuseFlagView> abuseFlags(@RequestHeader("Authorization") String authorization, @RequestParam int page,
                                      @RequestParam int size);

    @PutMapping("/api/incidents/abuse-flags/{id}/review")
    void reviewAbuseFlag(@RequestHeader("Authorization") String authorization, @PathVariable UUID id);

    @PutMapping("/api/incidents/{id}/visibility")
    void visibility(@RequestHeader("Authorization") String authorization, @PathVariable UUID id, @RequestParam boolean hidden);

    @PostMapping("/api/incidents/{id}/complaints")
    UUID complain(@RequestHeader("Authorization") String authorization, @PathVariable UUID id, @RequestBody ComplaintInput input);

    @GetMapping("/api/incidents/complaints")
    ApiPage<ComplaintView> complaints(@RequestHeader("Authorization") String authorization, @RequestParam ComplaintStatus status,
                                      @RequestParam int page);

    @PutMapping("/api/incidents/complaints/{id}")
    void decide(@RequestHeader("Authorization") String authorization, @PathVariable UUID id, @RequestBody ComplaintDecision decision);

    @GetMapping("/api/incidents/notifications")
    ApiPage<NotificationView> notifications(@RequestHeader("Authorization") String authorization, @RequestParam int page,
                                             @RequestParam boolean unread, @RequestParam int size);

    @PutMapping("/api/incidents/notifications/read-all")
    void readAll(@RequestHeader("Authorization") String authorization);

    @PutMapping("/api/incidents/notifications/{id}")
    void read(@RequestHeader("Authorization") String authorization, @PathVariable long id);

    @GetMapping("/api/incidents/reputation")
    Reputation reputation(@RequestHeader("Authorization") String authorization);

    @GetMapping("/api/incidents/analytics")
    Statistics statistics(@RequestHeader("Authorization") String authorization);

    @GetMapping("/api/incidents/analytics/dashboard")
    AnalyticsDashboard dashboard(@RequestHeader("Authorization") String authorization,
                                 @org.springframework.cloud.openfeign.SpringQueryMap AnalyticsFilter filter);

    @GetMapping("/api/incidents/priority")
    PriorityWeights weights(@RequestHeader("Authorization") String authorization);

    @GetMapping("/api/incidents/priority/zones")
    List<ZoneWeight> zoneWeights(@RequestHeader("Authorization") String authorization);

    @PostMapping("/api/incidents/priority/preview")
    List<PriorityPreview> previewPriorities(@RequestHeader("Authorization") String authorization,
                                             @RequestBody PriorityWeights proposed);

    @PutMapping("/api/incidents/priority")
    void weights(@RequestHeader("Authorization") String authorization, @RequestBody PriorityWeights weights);

    @PutMapping("/api/incidents/priority/zones")
    void zoneWeight(@RequestHeader("Authorization") String authorization, @RequestBody ZoneWeight weight);
}
