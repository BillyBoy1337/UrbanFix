package pt.urbanfix.incidents;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.Actor;
import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.WorkflowContracts.*;

@RestController
@RequestMapping("/api/incidents")
class WorkflowController {
    private final WorkflowService workflow;
    private final CommunityService community;
    private final AnalyticsService analytics;

    WorkflowController(WorkflowService workflow, CommunityService community, AnalyticsService analytics) {
        this.workflow = workflow;
        this.community = community;
        this.analytics = analytics;
    }

    @PutMapping("/{id}/state")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void state(@PathVariable UUID id, @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization,
               @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal, @Valid @RequestBody Change input) {
        workflow.change(id, Actor.require(principal, Role.MODERATOR, Role.ASSET_OPERATOR, Role.TECHNICAL_TEAM),
                authorization, input);
    }

    @PutMapping("/{id}/reports/{report}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void moderate(@PathVariable UUID id, @PathVariable UUID report, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                  @Valid @RequestBody ReportDecision decision) {
        workflow.moderate(id, report, Actor.require(principal, Role.MODERATOR), decision);
    }

    @PostMapping("/{id}/reports/{report}/abuse-flags")
    @ResponseStatus(HttpStatus.CREATED)
    UUID flagAbusiveReporter(@PathVariable UUID id, @PathVariable UUID report,
                             @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                             @Valid @RequestBody AbuseFlagInput input) {
        return community.flagAbusiveReporter(id, report, Actor.require(principal, Role.MODERATOR), input);
    }

    @GetMapping("/abuse-flags")
    ApiPage<AbuseFlagView> abuseFlags(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "24") int size) {
        Actor.require(principal, Role.ADMIN);
        return community.abuseFlags(page, size);
    }

    @PutMapping("/abuse-flags/{id}/review")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reviewAbuseFlag(@PathVariable UUID id, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        community.reviewAbuseFlag(id, Actor.require(principal, Role.ADMIN));
    }

    @PutMapping("/{id}/visibility")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void visibility(@PathVariable UUID id, @RequestParam boolean hidden, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        Actor.require(principal, Role.ADMIN);
        workflow.hide(id, hidden);
    }

    @GetMapping("/reputation")
    Reputation reputation(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        return workflow.reputation(Actor.require(principal, Role.values()).id());
    }

    @PostMapping("/{id}/complaints")
    @ResponseStatus(HttpStatus.CREATED)
    UUID complain(@PathVariable UUID id, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                  @Valid @RequestBody ComplaintInput input) {
        return community.complain(id, Actor.require(principal, Role.CITIZEN), input);
    }

    @GetMapping("/complaints")
    ApiPage<ComplaintView> complaints(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                                      @RequestParam(required = false) ComplaintStatus status,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "24") int size) {
        Actor.require(principal, Role.MODERATOR, Role.ADMIN);
        return community.complaints(status, page, size);
    }

    @PutMapping("/complaints/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resolveComplaint(@PathVariable UUID id, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                          @Valid @RequestBody ComplaintDecision decision) {
        community.decide(id, Actor.require(principal, Role.MODERATOR), decision);
    }

    @GetMapping("/notifications")
    ApiPage<NotificationView> notifications(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "24") int size,
                                            @RequestParam(defaultValue = "false") boolean unread) {
        return community.inbox(Actor.require(principal, Role.values()).id(), page, size, unread);
    }

    @PutMapping("/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void readAll(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        community.readAll(Actor.require(principal, Role.values()).id());
    }

    @PutMapping("/notifications/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void read(@PathVariable long id, @AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        community.read(Actor.require(principal, Role.values()).id(), id);
    }

    @GetMapping("/analytics")
    Statistics analytics(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        Actor.require(principal, Role.ADMIN);
        return analytics.statistics();
    }

    @GetMapping("/analytics/dashboard")
    AnalyticsDashboard dashboard(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                                 @Valid @ModelAttribute AnalyticsFilter filter) {
        Actor.require(principal, Role.ADMIN);
        return analytics.dashboard(filter);
    }

    @GetMapping("/priority")
    PriorityWeights weights(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        Actor.require(principal, Role.ADMIN);
        return analytics.weights();
    }

    @GetMapping("/priority/zones")
    List<ZoneWeight> zones(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal) {
        Actor.require(principal, Role.ADMIN);
        return analytics.zones();
    }

    @PostMapping("/priority/preview")
    List<PriorityPreview> preview(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                                  @Valid @RequestBody PriorityWeights proposed) {
        Actor.require(principal, Role.ADMIN);
        return analytics.preview(proposed);
    }

    @PutMapping("/priority")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void priority(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal, @Valid @RequestBody PriorityWeights input) {
        Actor.require(principal, Role.ADMIN);
        analytics.update(input);
    }

    @PutMapping("/priority/zones")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void zone(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal, @Valid @RequestBody ZoneWeight input) {
        Actor.require(principal, Role.ADMIN);
        analytics.update(input);
    }
}
