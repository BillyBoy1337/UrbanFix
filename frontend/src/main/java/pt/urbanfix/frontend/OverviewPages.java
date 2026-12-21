package pt.urbanfix.frontend;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import feign.FeignException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.server.ResponseStatusException;
import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.IncidentContracts.IncidentCard;
import pt.urbanfix.shared.IncidentContracts.CitizenScope;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.WorkflowContracts.ComplaintStatus;

@Controller
class OverviewPages {
    static final String UNAVAILABLE = "Unavailable";
    private static final Set<String> OPEN_STATES = Set.of("NEW", "VALIDATED", "ASSIGNED", "IN_PROGRESS");
    private final IncidentUiClient incidents;
    private final InventoryUiClient inventory;
    private final IdentityUiClient identity;
    private final PlatformStatus platform;

    OverviewPages(IncidentUiClient incidents, InventoryUiClient inventory, IdentityUiClient identity,
                  PlatformStatus platform) {
        this.incidents = incidents;
        this.inventory = inventory;
        this.identity = identity;
        this.platform = platform;
    }

    @GetMapping("/overview")
    String overview(@AuthenticationPrincipal SessionUser session, @RequestAttribute Profile viewer, Model model) {
        String token = session.authorization();
        var dashboard = switch (viewer.role()) {
            case CITIZEN -> citizen(token);
            case ASSET_OPERATOR -> operator(token);
            case TECHNICAL_TEAM -> team(token);
            case MODERATOR -> moderator(token);
            case ADMIN -> admin(token);
        };
        model.addAttribute("dashboard", dashboard);
        if (viewer.role() == Role.ADMIN) model.addAttribute("platform", platform.current());
        return "overview";
    }

    private Dashboard citizen(String token) {
        var reputation = incidents.reputation(token);
        var updates = incidents.notifications(token, 0, true, 1);
        var reported = incidents.list(token, null, null, null, null, 2500,
                false, 0, null, null, CitizenScope.REPORTED, 5);
        var active = incidents.list(token, null, null, null, null, 2500,
                true, 0, null, null, CitizenScope.REPORTED, 1);
        var confirmed = incidents.list(token, null, null, null, null, 2500,
                false, 0, null, null, CitizenScope.CONFIRMED, 1);
        return new Dashboard("Your charging community", "Find a charger, report a fault and follow repair updates.",
                "/chargers", "Find a charger to report", "/notifications", "Read notifications",
                List.of(new Metric("Contribution score", reputation.score(), "/profile"),
                        new Metric("My active reports", active.total(), "/incidents?zone=&scope=REPORTED&active=true"),
                        new Metric("Confirmed by me", confirmed.total(), "/incidents?zone=&scope=CONFIRMED"),
                        new Metric("Unread notifications", updates.total(), "/notifications?unread=true")),
                "My recent reports", reported.items(), "/incidents?zone=&scope=REPORTED");
    }

    private Dashboard operator(String token) {
        var queue = latest(token, null, true);
        var awaitingAssignment = latest(token, State.VALIDATED, true);
        return new Dashboard("Operations overview", "Review your highest priority incidents and schedule repairs for your charging network.",
                "/incidents?zone=", "Open priority queue", "/operator/chargers", "Manage chargers",
                List.of(new Metric("Active incidents", queue.total(), "/incidents?zone=&active=true"),
                        new Metric("Awaiting assignment", awaitingAssignment.total(), "/incidents?zone=&state=VALIDATED"),
                        stateMetric(token, "Assigned", State.ASSIGNED),
                        stateMetric(token, "Repairs in progress", State.IN_PROGRESS),
                        stateMetric(token, "Awaiting closure", State.RESOLVED),
                        new Metric("Owned chargers", inventory.owned(token, 0).total(), "/operator/chargers")),
                "Highest priority", queue.items(), "/incidents?zone=");
    }

    private Dashboard team(String token) {
        var tasks = latest(token, null, false);
        return new Dashboard("Maintenance overview", "Check assigned faults, update repair progress and attach evidence from the field.",
                "/incidents?zone=", "Open assigned work", "/chargers", "View charging network",
                List.of(new Metric("Assigned incidents", tasks.total(), "/incidents?zone="),
                        stateMetric(token, "Ready to start", State.ASSIGNED),
                        stateMetric(token, "In progress", State.IN_PROGRESS),
                        stateMetric(token, "Resolved repairs", State.RESOLVED),
                        stateMetric(token, "Closed repairs", State.CLOSED)),
                "Latest assignments", tasks.items(), "/incidents?zone=");
    }

    private Dashboard moderator(String token) {
        var review = latest(token, State.NEW, false);
        var complaints = incidents.complaints(token, ComplaintStatus.OPEN, 0);
        return new Dashboard("Review centre", "Assess new evidence, validate faults and resolve community complaints.",
                "/incidents?zone=&state=NEW", "Review new incidents", "/moderation/complaints", "Review complaints",
                List.of(new Metric("New incidents", review.total(), "/incidents?zone=&state=NEW"),
                        new Metric("Open complaints", complaints.total(), "/moderation/complaints"),
                        new Metric("Upheld complaints", incidents.complaints(token, ComplaintStatus.UPHELD, 0).total(),
                                "/moderation/complaints?status=UPHELD"),
                        new Metric("Dismissed complaints", incidents.complaints(token, ComplaintStatus.DISMISSED, 0).total(),
                                "/moderation/complaints?status=DISMISSED")),
                "Incidents awaiting review", review.items(), "/incidents?zone=&state=NEW");
    }

    private Dashboard admin(String token) {
        // Service status matters most during an outage, so one failed dependency must not hide this page.
        var states = available(() -> incidents.statistics(token).byState());
        Object active = states == null ? UNAVAILABLE : states.stream()
                .filter(count -> OPEN_STATES.contains(count.label().toUpperCase(java.util.Locale.ROOT).replace(' ', '_')))
                .mapToLong(count -> count.value()).sum();
        Object total = states == null ? UNAVAILABLE : states.stream().mapToLong(count -> count.value()).sum();
        Object accounts = available(() -> identity.accounts(token, 0, null, null, null).total());
        Object flags = states == null ? null : available(() -> incidents.abuseFlags(token, 0, 1).total());
        var recent = states == null ? null : available(() -> latest(token, null, false).items());
        return new Dashboard("Platform overview", "Monitor charger maintenance, review accounts and manage the incident catalogue.",
                "/admin/analytics", "Open analytics", "/admin/accounts", "Manage accounts",
                List.of(new Metric("Visible incident history", total, null),
                        new Metric("Active incidents", active, "/incidents?zone=&active=true"),
                        new Metric("Accounts", accounts == null ? UNAVAILABLE : accounts, "/admin/accounts"),
                        new Metric("Abuse flags", flags == null ? UNAVAILABLE : flags, "/admin/abuse-flags")),
                "Recent incidents", recent, "/incidents?zone=");
    }

    /** Returns null for an outage. Rejected requests still reach PageErrors. */
    private static <T> T available(Supplier<T> request) {
        try {
            return request.get();
        } catch (ResponseStatusException failure) {
            if (!failure.getStatusCode().is5xxServerError()) throw failure;
        } catch (FeignException failure) {
            if (failure.status() >= 400 && failure.status() < 500) throw failure;
        }
        return null;
    }

    private ApiPage<IncidentCard> latest(String token, State state, boolean priority) {
        return incidents.list(token, null, state, null, null, 2500, priority, 0, null, null, null, 5);
    }

    private Metric stateMetric(String token, String label, State state) {
        return new Metric(label, latest(token, state, false).total(), "/incidents?zone=&state=" + state.name());
    }

    record Metric(String label, Object count, String path) {}

    record Dashboard(String title, String description, String primaryPath, String primaryLabel,
                     String secondaryPath, String secondaryLabel, List<Metric> metrics,
                     String incidentsTitle, List<IncidentCard> incidents, String listPath) {
        Dashboard {
            incidents = incidents == null ? null : incidents.stream().limit(5).toList();
        }
    }
}
