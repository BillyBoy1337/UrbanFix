package pt.urbanfix.incidents;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import pt.urbanfix.shared.AccountContracts.Profile;
import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.AccountContracts.Theme;
import pt.urbanfix.shared.AccountContracts.Team;
import pt.urbanfix.shared.AssetContracts.ChargerView;
import pt.urbanfix.shared.AssetContracts.FaultType;
import pt.urbanfix.shared.IncidentContracts.ChargerFaultStatus;
import pt.urbanfix.shared.IncidentContracts.CitizenScope;
import pt.urbanfix.shared.IncidentContracts.ReportFields;
import pt.urbanfix.shared.IncidentContracts.Severity;
import pt.urbanfix.shared.IncidentContracts.Submission;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.IncidentContracts.ReportStatus;
import pt.urbanfix.shared.WorkflowContracts.*;
import pt.urbanfix.shared.PhotoContracts.UploadedBatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@Testcontainers
@SpringBootTest(properties = {"eureka.client.enabled=false", "URBANFIX_INTERNAL_SECRET=integration-only-secret-32-characters"})
class ReportGroupingIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    @Autowired private ReportSubmission submissions;
    @Autowired private IncidentReadService reader;
    @Autowired private IncidentQuery queries;
    @Autowired private JdbcClient database;
    @Autowired private WorkflowService workflow;
    @Autowired private CommunityService community;
    @Autowired private AnalyticsService analytics;
    @MockitoBean private ReportingClients.Assets assets;
    @MockitoBean private ReportingClients.Photos photos;
    @MockitoBean private ReportingClients.Teams teams;

    private UUID operator;
    private final java.util.Map<UUID, Double> chargerLatitudes = new java.util.concurrent.ConcurrentHashMap<>();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @BeforeEach
    void stubs() {
        operator = UUID.randomUUID();
        when(assets.charger(any())).thenAnswer(invocation -> new ChargerView(invocation.getArgument(0),
                operator, "Integration charger", "Test address", "Centro",
                chargerLatitudes.getOrDefault(invocation.getArgument(0), 39.823), -7.49143, "EV_CHARGER",
                "Type 2", BigDecimal.valueOf(22), new BigDecimal("0.33"), true));
        when(assets.faultTypes("EV_CHARGER")).thenReturn(List.of(
                new FaultType("NOT_CHARGING", "Not charging"), new FaultType("DAMAGED_SOCKET", "Damaged socket")));
        when(photos.save(anyString(), any())).thenAnswer(call -> new UploadedBatch(List.of(UUID.randomUUID())));
    }

    @Test
    void concurrentNearbyReportsGroupAndRetriesKeepTheOriginalReport() throws Exception {
        UUID citizen = UUID.randomUUID();
        var first = submission(UUID.randomUUID(), UUID.randomUUID(), "39.82300", Severity.LOW);
        var nearby = submission(UUID.randomUUID(), UUID.randomUUID(), "39.82308", Severity.HIGH);
        try (var pool = Executors.newFixedThreadPool(3)) {
            var a = pool.submit(() -> submissions.submit(citizen, first));
            var retry = pool.submit(() -> submissions.submit(citizen, first));
            var b = pool.submit(() -> submissions.submit(UUID.randomUUID(), nearby));
            var receipt = a.get();
            assertThat(retry.get()).isEqualTo(receipt);
            assertThat(b.get().incidentId()).isEqualTo(receipt.incidentId());

            var profile = citizen(citizen);
            reader.confirm(receipt.incidentId(), profile);
            reader.confirm(receipt.incidentId(), profile);
            var detail = reader.details(receipt.incidentId(), profile);
            assertThat(detail.incident().reportCount()).isEqualTo(2);
            assertThat(detail.incident().severityLevel()).isEqualTo(3);
            assertThat(detail.incident().confirmationCount()).isEqualTo(1);
            assertThat(detail.history()).hasSize(1);
            assertThatThrownBy(() -> submissions.submit(citizen,
                    submission(first.key(), first.report().assetId(), "39.82300", Severity.MEDIUM)))
                    .isInstanceOfSatisfying(ResponseStatusException.class, mismatch ->
                            assertThat(mismatch.getStatusCode().value()).isEqualTo(409));
        }
    }

    @Test
    void separatesDistantExpiredAndResolvedIncidents() {
        var citizen = UUID.randomUUID();
        var asset = UUID.randomUUID();
        var first = submissions.submit(citizen, submission(UUID.randomUUID(), asset, "39.82300", Severity.MEDIUM));
        var farCharger = chargerAt(39.82400);
        var far = submissions.submit(citizen, submission(UUID.randomUUID(), farCharger, "39.82400", Severity.MEDIUM));
        assertThat(far.incidentId()).isNotEqualTo(first.incidentId());
        database.sql("UPDATE incident SET created_at=now()-interval '25 hours' WHERE id=:id")
                .param("id", first.incidentId()).update();
        var next = submissions.submit(citizen, submission(UUID.randomUUID(), asset, "39.82300", Severity.MEDIUM));
        assertThat(next.incidentId()).isNotEqualTo(first.incidentId());
        database.sql("UPDATE incident SET state='RESOLVED' WHERE id=:id").param("id", next.incidentId()).update();
        var afterResolved = submissions.submit(citizen, submission(UUID.randomUUID(), asset, "39.82300", Severity.MEDIUM));
        assertThat(afterResolved.incidentId()).isNotEqualTo(next.incidentId());
        database.sql("UPDATE incident SET state='CLOSED' WHERE id=:id").param("id", afterResolved.incidentId()).update();
        var afterClosed = submissions.submit(citizen, submission(UUID.randomUUID(), asset, "39.82300", Severity.MEDIUM));
        assertThat(afterClosed.incidentId()).isNotEqualTo(afterResolved.incidentId());
        database.sql("UPDATE incident SET state='REJECTED' WHERE id=:id").param("id", afterClosed.incidentId()).update();
        var afterRejected = submissions.submit(citizen, submission(UUID.randomUUID(), asset, "39.82300", Severity.MEDIUM));
        assertThat(afterRejected.incidentId()).isNotEqualTo(afterClosed.incidentId());
        var otherType = new Submission(UUID.randomUUID(), new ReportFields(asset, "DAMAGED_SOCKET", "The socket is damaged",
                Severity.MEDIUM, new BigDecimal("39.82300"), new BigDecimal("-7.49143")), List.of(new byte[] {1, 2}));
        assertThat(submissions.submit(citizen, otherType).incidentId()).isNotEqualTo(afterRejected.incidentId());
    }

    @Test
    void previewUsesQueueFormulaWithoutSavingAndExcludesTerminalIncidents() {
        var viewer = citizen(UUID.randomUUID());
        var owner = profile(operator, Role.ASSET_OPERATOR);
        var original = analytics.weights();
        var asset = UUID.randomUUID();
        var incident = submissions.submit(viewer.id(),
                submission(UUID.randomUUID(), asset, "39.82300", Severity.HIGH)).incidentId();
        for (int report = 0; report < 5; report++) {
            submissions.submit(UUID.randomUUID(), submission(UUID.randomUUID(), asset, "39.82300", Severity.HIGH));
        }
        assertThat(queries.list(viewer, null, null, null, null, 2500, false, 0, 24, null, asset, CitizenScope.REPORTED)
                .items()).extracting(card -> card.id()).containsExactly(incident);
        assertThat(queries.list(viewer, null, null, null, null, 2500, false, 0, 24, null, asset, CitizenScope.CONFIRMED)
                .items()).isEmpty();

        var row = analytics.preview(original).stream().filter(card -> card.incidentId().equals(incident))
                .findFirst().orElseThrow();
        assertThat(row.proposedScore()).isEqualTo(row.currentScore());
        assertThat(row.currentScore()).isEqualTo((long) queries.list(owner, null, null, null, null, 2500, true, 0, 24)
                .items().getFirst().priority());

        var proposed = new PriorityWeights(1000, 1000, 0);
        assertThat(analytics.preview(proposed)).anyMatch(card -> card.incidentId().equals(incident)
                && card.proposedScore() > card.currentScore());
        assertThat(analytics.weights()).isEqualTo(original);

        database.sql("UPDATE incident SET state='CLOSED' WHERE id=:id").param("id", incident).update();
        assertThat(analytics.preview(proposed)).noneMatch(card -> card.incidentId().equals(incident));
    }

    @Test
    void networkMarkersExcludeRejectedEvidenceAndHiddenIncidents() {
        var viewer = citizen(UUID.randomUUID());
        var moderator = profile(UUID.randomUUID(), Role.MODERATOR);
        var asset = UUID.randomUUID();
        var emptyAsset = UUID.randomUUID();
        var high = submissions.submit(viewer.id(), submission(UUID.randomUUID(), asset, "39.82300", Severity.HIGH));
        submissions.submit(viewer.id(), submission(UUID.randomUUID(), asset, "39.82300", Severity.LOW));

        assertThat(queries.publicFaultStatuses(List.of(asset, emptyAsset)))
                .containsEntry(asset, ChargerFaultStatus.URGENT).containsEntry(emptyAsset, ChargerFaultStatus.HEALTHY);
        workflow.moderate(high.incidentId(), high.reportId(), moderator, new ReportDecision(ReportStatus.REJECTED, "Wrong fault"));
        assertThat(queries.publicFaultStatuses(List.of(asset))).containsEntry(asset, ChargerFaultStatus.REPORTED);
        assertThat(queries.list(viewer, null, null, null, null, 2500, false, 0, 24, Severity.LOW).items())
                .anyMatch(card -> card.id().equals(high.incidentId()));
        database.sql("UPDATE incident SET hidden=true WHERE id=:id").param("id", high.incidentId()).update();
        assertThat(queries.publicFaultStatuses(List.of(asset))).containsEntry(asset, ChargerFaultStatus.HEALTHY);
    }

    @Test
    void roleTransitionsNotifyReportersAndConfirmersAndPreserveHistory() {
        var citizen = citizen(UUID.randomUUID());
        var confirmer = citizen(UUID.randomUUID());
        var moderator = profile(UUID.randomUUID(), Role.MODERATOR);
        var owner = profile(operator, Role.ASSET_OPERATOR);
        var otherOperator = profile(UUID.randomUUID(), Role.ASSET_OPERATOR);
        var team = profile(UUID.randomUUID(), Role.TECHNICAL_TEAM);
        when(teams.owned("Bearer operator")).thenReturn(List.of(new Team(team.id(), "Repair team")));

        var receipt = submissions.submit(citizen.id(), submission(UUID.randomUUID(), UUID.randomUUID(), "39.82300", Severity.LOW));
        var id = receipt.incidentId();
        reader.confirm(id, confirmer);
        assertThatThrownBy(() -> workflow.change(id, moderator, "Bearer moderator", change(State.VALIDATED, null)))
                .isInstanceOf(ResponseStatusException.class);
        workflow.moderate(id, receipt.reportId(), moderator, new ReportDecision(ReportStatus.ACCEPTED, "Confirmed"));
        workflow.moderate(id, receipt.reportId(), moderator, new ReportDecision(ReportStatus.ACCEPTED, "Confirmed"));
        assertThat(database.sql("SELECT count(*) FROM report_decision WHERE report_id=:report")
                .param("report", receipt.reportId()).query(Long.class).single()).isEqualTo(1);
        workflow.change(id, moderator, "Bearer moderator", change(State.VALIDATED, null));
        assertThatThrownBy(() -> workflow.change(id, otherOperator, "Bearer operator", change(State.ASSIGNED, team.id())))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(403));
        workflow.change(id, owner, "Bearer operator", change(State.ASSIGNED, team.id()));
        assertThatThrownBy(() -> workflow.change(id, team, "Bearer team", change(State.RESOLVED, null)))
                .isInstanceOf(ResponseStatusException.class);
        workflow.change(id, team, "Bearer team", change(State.IN_PROGRESS, null));
        workflow.change(id, team, "Bearer team", new Change(State.RESOLVED, null, "Repaired", new byte[] {1}));
        workflow.change(id, owner, "Bearer operator", change(State.CLOSED, null));
        var closed = reader.details(id, citizen);
        assertThat(closed.history().stream().map(event -> event.nextState()).toList())
                .containsExactly(State.NEW, State.VALIDATED, State.ASSIGNED, State.IN_PROGRESS, State.RESOLVED, State.CLOSED);
        assertThat(closed.resolutionPhoto()).isNotNull();
        assertThat(queries.list(owner, null, State.CLOSED, null, null, 2500, true, 0, 20).total()).isZero();
        assertThat(community.inbox(citizen.id(), 0, 20).total()).isEqualTo(6);
        assertThat(community.inbox(confirmer.id(), 0, 20).total()).isEqualTo(5);
        assertThat(community.inbox(citizen.id(), 0, 1, true).total()).isEqualTo(6);
        community.readAll(citizen.id());
        community.readAll(citizen.id());
        assertThat(community.inbox(citizen.id(), 0, 1, true).total()).isZero();
        assertThat(community.inbox(citizen.id(), 0, 20).total()).isEqualTo(6);
        assertThat(community.inbox(confirmer.id(), 0, 1, true).total()).isEqualTo(5);
        assertThat(workflow.reputation(citizen.id()).score()).isEqualTo(1);
    }

    @Test
    void rejectionExcludesReportsAndAgeAndZoneWeightsUpdatePriority() {
        var citizen = citizen(UUID.randomUUID());
        var moderator = profile(UUID.randomUUID(), Role.MODERATOR);
        var charger = UUID.randomUUID();
        var a = submissions.submit(citizen.id(), submission(UUID.randomUUID(), charger, "39.82300", Severity.HIGH));
        var b = submissions.submit(citizen.id(), submission(UUID.randomUUID(), charger, "39.82300", Severity.LOW));
        var id = a.incidentId();
        var complaintInput = new ComplaintInput(UUID.randomUUID(), a.reportId(), "Incorrect severity");
        var complaintId = community.complain(id, citizen, complaintInput);
        assertThat(community.complain(id, citizen, complaintInput)).isEqualTo(complaintId);
        community.decide(complaintId, moderator, new ComplaintDecision(ComplaintStatus.UPHELD, "Checked the details"));
        assertThat(community.complaints(ComplaintStatus.UPHELD, 0, 20).items()).anyMatch(item -> item.id().equals(complaintId));
        assertThat(community.inbox(citizen.id(), 0, 20).items()).filteredOn(item -> item.complaintStatus() != null)
                .singleElement().satisfies(item -> {
                    assertThat(item.complaintStatus()).isEqualTo(ComplaintStatus.UPHELD);
                    assertThat(item.state()).isNull();
                    assertThat(item.incidentId()).isEqualTo(id);
                    assertThat(item.message()).isEqualTo("Checked the details");
                });
        assertThatThrownBy(() -> community.decide(complaintId, moderator, new ComplaintDecision(ComplaintStatus.DISMISSED, "Again")))
                .isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(409));
        assertThat(community.inbox(citizen.id(), 0, 20).items()).filteredOn(item -> item.complaintStatus() != null).hasSize(1);

        workflow.moderate(id, a.reportId(), moderator, new ReportDecision(ReportStatus.REJECTED, "Incorrect severity"));
        var weighted = reader.details(id, citizen).incident();
        assertThat(weighted.reportCount()).isEqualTo(1);
        assertThat(weighted.severityLevel()).isEqualTo(1);
        assertThat(weighted.priority()).isEqualTo(22);
        database.sql("UPDATE incident SET created_at=now()-interval '49 hours' WHERE id=:id").param("id", id).update();
        analytics.update(new ZoneWeight("Centro", 7));
        assertThat(reader.details(id, citizen).incident().priority()).isEqualTo(31);
        analytics.update(new ZoneWeight("Centro", 0));

        workflow.moderate(id, b.reportId(), moderator, new ReportDecision(ReportStatus.REJECTED, "Duplicate evidence"));
        assertThat(reader.details(id, citizen).incident().state()).isEqualTo(State.REJECTED);
        assertThat(workflow.reputation(citizen.id()).score()).isEqualTo(-2);
    }

    @Test
    void concurrentComplaintRetriesCreateOneComplaintAndDifferentKeysRemainDistinct() throws Exception {
        var citizen = citizen(UUID.randomUUID());
        var receipt = submissions.submit(citizen.id(), submission(UUID.randomUUID(), UUID.randomUUID(), "39.82300", Severity.LOW));
        var complaint = new ComplaintInput(UUID.randomUUID(), receipt.reportId(), "Please review this report.");
        UUID firstId;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> community.complain(receipt.incidentId(), citizen, complaint));
            var retry = pool.submit(() -> community.complain(receipt.incidentId(), citizen, complaint));
            firstId = first.get();
            assertThat(firstId).isEqualTo(retry.get());
        }
        assertThat(database.sql("SELECT count(*) FROM complaint WHERE citizen_id=:citizen")
                .param("citizen", citizen.id()).query(Long.class).single()).isEqualTo(1);
        assertThatThrownBy(() -> community.complain(receipt.incidentId(), citizen,
                new ComplaintInput(complaint.idempotencyKey(), receipt.reportId(), "Changed details")))
                .isInstanceOfSatisfying(ResponseStatusException.class, conflict ->
                        assertThat(conflict.getStatusCode().value()).isEqualTo(409));
        var distinct = community.complain(receipt.incidentId(), citizen,
                new ComplaintInput(UUID.randomUUID(), receipt.reportId(), "A separate concern."));
        assertThat(distinct).isNotEqualTo(firstId);
        assertThat(database.sql("SELECT count(*) FROM complaint WHERE citizen_id=:citizen")
                .param("citizen", citizen.id()).query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void citizenListFiltersRejectedIncidentsByParticipation() {
        var reporter = citizen(UUID.randomUUID());
        var other = citizen(UUID.randomUUID());
        var receipt = submissions.submit(reporter.id(),
                submission(UUID.randomUUID(), UUID.randomUUID(), "39.82300", Severity.MEDIUM));
        database.sql("UPDATE incident SET state='REJECTED' WHERE id=:id").param("id", receipt.incidentId()).update();

        var visible = queries.list(reporter, "Centro", State.REJECTED, null, null, 2500, false, 0, 20);
        assertThat(visible.items()).anyMatch(card -> card.id().equals(receipt.incidentId()));
        assertThat(queries.list(other, "Centro", State.REJECTED, null, null, 2500, false, 0, 20).items())
                .noneMatch(card -> card.id().equals(receipt.incidentId()));
    }

    @Test
    void priorityUsesConfiguredWeightsAndBreaksTiesByIncidentId() {
        var citizen = citizen(UUID.randomUUID());
        var operatorProfile = profile(operator, Role.ASSET_OPERATOR);
        var first = submissions.submit(citizen.id(), submission(UUID.randomUUID(), chargerAt(39.82000), "39.82000", Severity.MEDIUM));
        var second = submissions.submit(citizen.id(), submission(UUID.randomUUID(), chargerAt(39.83000), "39.83000", Severity.MEDIUM));
        database.sql("UPDATE incident SET created_at=TIMESTAMPTZ '2020-01-01T00:00:00Z' WHERE id IN (:first,:second)")
                .param("first", first.incidentId()).param("second", second.incidentId()).update();
        analytics.update(new PriorityWeights(10, 3, 2));
        analytics.update(new ZoneWeight("Centro", 5));

        var ranked = queries.list(operatorProfile, null, null, null, null, 2500, true, 0, 20).items();
        var firstCard = ranked.stream().filter(card -> card.id().equals(first.incidentId())).findFirst().orElseThrow();
        var secondCard = ranked.stream().filter(card -> card.id().equals(second.incidentId())).findFirst().orElseThrow();
        int ageDays = database.sql("SELECT floor(extract(epoch FROM now()-TIMESTAMPTZ '2020-01-01T00:00:00Z')/86400)::int")
                .query(Integer.class).single();
        assertThat(firstCard.priority()).isEqualTo(secondCard.priority());
        assertThat(firstCard.priority()).isEqualTo(10 * 2 + 3 + 2 * ageDays + 5);
        var breakdown = firstCard.priorityBreakdown();
        assertThat(breakdown.severity()).isEqualTo(20);
        assertThat(breakdown.reports()).isEqualTo(3);
        assertThat(breakdown.age()).isEqualTo(2 * ageDays);
        assertThat(breakdown.zone()).isEqualTo(5);
        var expectedFirst = first.incidentId().toString().compareTo(second.incidentId().toString()) < 0
                ? first.incidentId() : second.incidentId();
        var expectedSecond = expectedFirst.equals(first.incidentId()) ? second.incidentId() : first.incidentId();
        assertThat(ranked.stream().map(card -> card.id()).toList()).containsExactly(expectedFirst, expectedSecond);
        analytics.update(new PriorityWeights(20, 2, 1));
        analytics.update(new ZoneWeight("Centro", 0));
    }

    @Test
    void moderatorAbuseFlagsAreDeduplicatedAndAdministratorsCanReviewThem() {
        var citizen = citizen(UUID.randomUUID());
        var moderator = profile(UUID.randomUUID(), Role.MODERATOR);
        var admin = profile(UUID.randomUUID(), Role.ADMIN);
        var receipt = submissions.submit(citizen.id(), submission(UUID.randomUUID(), UUID.randomUUID(), "39.82300", Severity.LOW));
        var flag = new AbuseFlagInput("Repeatedly submitted misleading evidence.");
        var flagId = community.flagAbusiveReporter(receipt.incidentId(), receipt.reportId(), moderator, flag);

        assertThat(community.flagAbusiveReporter(receipt.incidentId(), receipt.reportId(), moderator, flag)).isEqualTo(flagId);
        assertThatThrownBy(() -> community.flagAbusiveReporter(receipt.incidentId(), receipt.reportId(), moderator,
                new AbuseFlagInput("A different concern.")))
                .isInstanceOfSatisfying(ResponseStatusException.class, conflict ->
                        assertThat(conflict.getStatusCode().value()).isEqualTo(409));
        assertThat(community.abuseFlags(0, 20).items()).anySatisfy(view -> {
            assertThat(view.id()).isEqualTo(flagId);
            assertThat(view.citizenId()).isEqualTo(citizen.id());
            assertThat(view.status()).isEqualTo(AbuseFlagStatus.OPEN);
        });
        community.reviewAbuseFlag(flagId, admin);
        assertThat(community.abuseFlags(0, 20).items()).anySatisfy(view -> {
            assertThat(view.id()).isEqualTo(flagId);
            assertThat(view.status()).isEqualTo(AbuseFlagStatus.REVIEWED);
            assertThat(view.reviewedBy()).isEqualTo(admin.id());
            assertThat(view.reviewedAt()).isNotNull();
        });
        assertThatThrownBy(() -> community.reviewAbuseFlag(flagId, admin))
                .isInstanceOfSatisfying(ResponseStatusException.class, conflict ->
                        assertThat(conflict.getStatusCode().value()).isEqualTo(409));
    }

    @Test
    void dashboardFiltersAConsistentCohortAndUsesRecordedTransitionDates() {
        var citizen = UUID.randomUUID();
        var resolved = submissions.submit(citizen,
                submission(UUID.randomUUID(), chargerAt(39.82000), "39.82000", Severity.HIGH)).incidentId();
        var hidden = submissions.submit(citizen,
                submission(UUID.randomUUID(), chargerAt(39.82500), "39.82500", Severity.HIGH)).incidentId();
        var zone = "Analytics test zone";
        database.sql("""
                UPDATE incident SET zone=:zone, created_at=now() - interval '2 days', hidden=true WHERE id=:hidden
                """).param("zone", zone).param("hidden", hidden).update();
        database.sql("""
                UPDATE incident SET zone=:zone, created_at=now() - interval '2 days', state='CLOSED',
                    resolved_at=now() - interval '2 days' + interval '15 seconds' WHERE id=:id
                """).param("zone", zone).param("id", resolved).update();
        database.sql("""
                INSERT INTO incident_transition(incident_id,actor_id,previous_state,next_state,reason,occurred_at)
                VALUES(:id,:actor,'RESOLVED','CLOSED','Checked repair',now() - interval '1 day')
                """).param("id", resolved).param("actor", operator).update();

        var filtered = analytics.dashboard(new AnalyticsFilter(7, State.CLOSED, 3, zone.toLowerCase(java.util.Locale.ROOT),
                null, null, null, null, 0));
        assertThat(filtered.totals()).isEqualTo(new AnalyticsTotals(1, 0, 0, 1, 0, 15.0));
        assertThat(filtered.bySeverity()).containsExactly(new Count("3", 1));
        assertThat(filtered.heat()).hasSize(1);
        assertThat(filtered.incidents()).extracting(AnalyticsIncident::id).containsExactly(resolved);
        assertThat(filtered.trend()).hasSize(7);
        assertThat(filtered.trend().stream().mapToLong(IncidentDay::reported).sum()).isEqualTo(1);
        assertThat(filtered.trend().stream().mapToLong(IncidentDay::resolved).sum()).isEqualTo(1);
        assertThat(filtered.trend().stream().mapToLong(IncidentDay::closed).sum()).isEqualTo(1);

        var empty = analytics.dashboard(new AnalyticsFilter(7, null, 1, zone, null, null, null, null, 0));
        assertThat(empty.totals().total()).isZero();
        assertThat(empty.totals().resolutionSeconds()).isNull();
        assertThat(empty.incidents()).isEmpty();
        assertThat(empty.heat()).isEmpty();
    }

    @Test
    void radiusComparesChargerPositionsAndKeepsTheReportedPosition() {
        // One degree of latitude is about 111.2 km, so 0.00020 is about 22 m and 0.00025 about 28 m.
        var origin = chargerAt(39.90000);
        var within = chargerAt(39.90020);
        var outside = chargerAt(39.89975);
        var first = submissions.submit(UUID.randomUUID(), submission(UUID.randomUUID(), origin, "10.5", Severity.MEDIUM));
        assertThat(submissions.submit(UUID.randomUUID(), submission(UUID.randomUUID(), within, "39.90020", Severity.LOW))
                .incidentId()).isEqualTo(first.incidentId());
        assertThat(submissions.submit(UUID.randomUUID(), submission(UUID.randomUUID(), origin, "39.90000", Severity.LOW))
                .incidentId()).isEqualTo(first.incidentId());
        // This reporter stood beside the first one but selected a charger beyond the radius.
        assertThat(submissions.submit(UUID.randomUUID(), submission(UUID.randomUUID(), outside, "10.5", Severity.LOW))
                .incidentId()).isNotEqualTo(first.incidentId());

        var detail = reader.details(first.incidentId(), profile(operator, Role.ASSET_OPERATOR));
        assertThat(detail.incident().latitude()).isEqualTo(39.9);
        assertThat(detail.incident().reportCount()).isEqualTo(3);
        assertThat(detail.reports()).extracting(report -> report.latitude()).contains(10.5);
        assertThat(database.sql("SELECT latitude FROM incident WHERE id=:id").param("id", first.incidentId())
                .query(Double.class).single()).isEqualTo(10.5);
        assertThat(analytics.statistics().heatPoints()).noneMatch(point -> point.latitude() < 30);
    }

    @Test
    void citizensDoNotReceiveStaffAccountsOrOtherReportersDetails() {
        var reporter = citizen(UUID.randomUUID());
        var moderator = profile(UUID.randomUUID(), Role.MODERATOR);
        var receipt = submissions.submit(reporter.id(), submission(UUID.randomUUID(), chargerAt(39.95), "39.95", Severity.LOW));
        workflow.moderate(receipt.incidentId(), receipt.reportId(), moderator, new ReportDecision(ReportStatus.ACCEPTED, "Confirmed"));
        workflow.change(receipt.incidentId(), moderator, "Bearer moderator", change(State.VALIDATED, null));

        var own = reader.details(receipt.incidentId(), reporter);
        assertThat(own.history()).extracting(event -> event.actorId()).containsExactly(reporter.id(), null);
        assertThat(own.reports().getFirst().reporterId()).isEqualTo(reporter.id());
        assertThat(own.incident().operatorId()).isNull();

        var other = reader.details(receipt.incidentId(), citizen(UUID.randomUUID()));
        assertThat(other.history()).hasSize(2).allMatch(event -> event.actorId() == null && event.reason() != null);
        assertThat(other.reports()).allMatch(report -> report.reporterId() == null && report.latitude() == null
                && report.longitude() == null && !report.photos().isEmpty());

        var audit = reader.details(receipt.incidentId(), moderator);
        assertThat(audit.history()).extracting(event -> event.actorId()).containsExactly(reporter.id(), moderator.id());
        assertThat(audit.incident().operatorId()).isEqualTo(operator);
    }

    @Test
    void teamsCanResolveWithoutAPhoto() {
        var moderator = profile(UUID.randomUUID(), Role.MODERATOR);
        var owner = profile(operator, Role.ASSET_OPERATOR);
        var team = profile(UUID.randomUUID(), Role.TECHNICAL_TEAM);
        when(teams.owned("Bearer operator")).thenReturn(List.of(new Team(team.id(), "Repair team")));
        var receipt = submissions.submit(UUID.randomUUID(), submission(UUID.randomUUID(), chargerAt(39.96), "39.96", Severity.LOW));
        var id = receipt.incidentId();
        workflow.moderate(id, receipt.reportId(), moderator, new ReportDecision(ReportStatus.ACCEPTED, "Confirmed"));
        workflow.change(id, moderator, "Bearer moderator", change(State.VALIDATED, null));
        workflow.change(id, owner, "Bearer operator", change(State.ASSIGNED, team.id()));
        workflow.change(id, team, "Bearer team", change(State.IN_PROGRESS, null));
        workflow.change(id, team, "Bearer team", change(State.RESOLVED, null));
        var details = reader.details(id, team);
        assertThat(details.incident().state()).isEqualTo(State.RESOLVED);
        assertThat(details.resolutionPhoto()).isNull();
    }

    @Test
    void backfillRecordsChargerPositionsAndRetriesAfterAnOutage() {
        var incident = submissions.submit(UUID.randomUUID(),
                submission(UUID.randomUUID(), chargerAt(39.97), "10.5", Severity.LOW)).incidentId();
        database.sql("UPDATE incident SET asset_latitude=NULL, asset_longitude=NULL WHERE id=:id").param("id", incident).update();
        var moderator = profile(UUID.randomUUID(), Role.MODERATOR);
        assertThat(reader.details(incident, moderator).incident().latitude()).isEqualTo(10.5);

        var offline = org.mockito.Mockito.mock(ReportingClients.Assets.class);
        when(offline.charger(any())).thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE));
        new AssetLocationBackfill(database, offline).fill();
        assertThat(reader.details(incident, moderator).incident().latitude()).isEqualTo(10.5);

        new AssetLocationBackfill(database, assets).fill();
        assertThat(reader.details(incident, moderator).incident().latitude()).isEqualTo(39.97);
        assertThat(database.sql("SELECT latitude FROM incident WHERE id=:id").param("id", incident)
                .query(Double.class).single()).isEqualTo(10.5);
    }

    private UUID chargerAt(double latitude) {
        UUID charger = UUID.randomUUID();
        chargerLatitudes.put(charger, latitude);
        return charger;
    }

    private static Change change(State next, UUID team) {
        return new Change(next, team, "Integration workflow action", null);
    }

    private static Submission submission(UUID key, UUID asset, String latitude, Severity severity) {
        return new Submission(key, new ReportFields(asset, "NOT_CHARGING", "Charging never starts", severity,
                new BigDecimal(latitude), new BigDecimal("-7.49143")), List.of(new byte[] {1, 2}));
    }

    private static Profile citizen(UUID id) {
        return profile(id, Role.CITIZEN);
    }

    private static Profile profile(UUID id, Role role) {
        return new Profile(id, "Workflow test user", "test@urbanfix.test", "", role, null, false, Theme.SYSTEM,
                true, 2500, "");
    }
}
