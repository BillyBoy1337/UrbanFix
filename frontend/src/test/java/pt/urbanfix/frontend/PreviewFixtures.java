package pt.urbanfix.frontend;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import feign.FeignException;
import feign.Request;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.server.ResponseStatusException;
import pt.urbanfix.shared.AccountContracts.*;
import pt.urbanfix.shared.ApiPage;
import pt.urbanfix.shared.AssetContracts.*;
import pt.urbanfix.shared.IncidentContracts.*;
import pt.urbanfix.shared.WorkflowContracts.*;

@TestConfiguration(proxyBeanMethods = false)
class PreviewFixtures {
    private static final String PASSWORD = "preview-only";
    private static final String CATEGORY = "EV_CHARGER";
    private static final String BEARER = "Bearer ";
    private static final Instant TODAY = Instant.now().truncatedTo(ChronoUnit.DAYS);
    private static final Profile CITIZEN = profile(1, "citizen", "Mariana Lopes", Role.CITIZEN, null);
    private static final Profile OPERATOR = profile(2, "operator", "Miguel Ferreira", Role.ASSET_OPERATOR, null);
    private static final Profile TEAM = profile(3, "team", "Clara Martins", Role.TECHNICAL_TEAM, OPERATOR.id());
    private static final Profile MODERATOR = profile(4, "moderator", "Beatriz Sousa", Role.MODERATOR, null);
    private static final Profile ADMIN = profile(5, "admin", "Inês Matos", Role.ADMIN, null);
    private static final List<Profile> ROLES = List.of(CITIZEN, OPERATOR, TEAM, MODERATOR, ADMIN);
    private static final List<FaultType> FAULTS = List.of(new FaultType("CONNECTOR", "Damaged connector"),
            new FaultType("DISPLAY", "Blank display"), new FaultType("PAYMENT", "Payment declined"));
    private static final List<ChargerView> CHARGERS = List.of(
            station(11, "Praça da Devesa", "Praça de Camões", "Centro", 39.82301, -7.49143, 22),
            station(12, "Devesa Express", "Praça de Camões", "Centro", 39.82302, -7.49143, 75),
            station(13, "Jardim do Paço", "Rua Bartolomeu da Costa", "Norte", 39.82922, -7.49165, 22),
            station(14, "Estação Ferroviária", "Largo da Estação", "Centro", 39.81581, -7.49505, 50),
            station(15, "Campus da Talagueira", "Avenida do Empresário", "Sul", 39.81242, -7.50047, 50),
            station(16, "Parque da Cruz de Montalvão", "Rua do Parque", "Poente", 39.8255, -7.5063, 22),
            station(17, "Zona Industrial", "Rua A", "Sul", 39.80064, -7.49085, 150));
    private static final List<IncidentCard> CARDS = List.of(
            incident(0, State.NEW, 0, 3, 1), incident(1, State.VALIDATED, 1, 2, 3),
            incident(2, State.ASSIGNED, 2, 1, 4), incident(3, State.IN_PROGRESS, 0, 3, 6),
            incident(4, State.RESOLVED, 2, 2, 9), incident(5, State.CLOSED, 1, 1, 28),
            incident(6, State.REJECTED, 1, 0, 12));
    private final Map<String, Profile> profiles = new ConcurrentHashMap<>(
            ROLES.stream().collect(Collectors.toMap(Profile::email, Function.identity())));

    @Bean
    PreviewLabels previewLabels() {
        return new PreviewLabels();
    }

    @ControllerAdvice
    static class PreviewLabels {
        @ModelAttribute("uiPreview")
        boolean preview() {
            return true;
        }

        @ModelAttribute("previewPassword")
        String password() {
            return PASSWORD;
        }

        @ModelAttribute("previewRoles")
        List<Profile> roles() {
            return ROLES;
        }
    }

    @Bean
    IdentityUiClient previewIdentity() {
        return new IdentityUiClient() {
            @Override public AccessToken login(Credentials request) {
                var profile = profiles.get(request.email());
                if (profile == null || !PASSWORD.equals(request.password())) throw denied();
                return new AccessToken(profile.id().toString(), 1800, profile);
            }

            @Override public Profile session(String authorization) { return viewer(authorization); }

            @Override public Profile update(String authorization, ProfileUpdate input) {
                Profile profile = viewer(authorization);
                if (!profile.email().equals(input.email())) throw readOnly();
                var updated = new Profile(profile.id(), input.displayName(), profile.email(), input.phone(),
                        profile.role(), profile.operatorId(), false, input.theme(), input.showMap(),
                        input.searchRadius(), input.defaultZone());
                profiles.put(profile.email(), updated);
                return updated;
            }

            @Override public ApiPage<Profile> accounts(String authorization, int page, String query, Role role, Boolean suspended) {
                return page(ROLES.stream().map(example -> profiles.get(example.email()))
                        .filter(profile -> role == null || profile.role() == role)
                        .filter(profile -> suspended == null || profile.suspended() == suspended)
                        .filter(profile -> query == null || (profile.displayName() + " " + profile.email())
                                .toLowerCase(java.util.Locale.ROOT).contains(query.strip().toLowerCase(java.util.Locale.ROOT)))
                        .toList(), page, 20);
            }

            @Override public List<OperatorOption> operators(String authorization) {
                return List.of(new OperatorOption(OPERATOR.id(), OPERATOR.displayName(), false));
            }

            @Override public void changeTheme(String authorization, ThemeUpdate update) {
                var profile = viewer(authorization);
                profiles.computeIfPresent(profile.email(), (email, value) -> new Profile(value.id(), value.displayName(),
                        email, value.phone(), value.role(), value.operatorId(), value.suspended(), update.theme(),
                        value.showMap(), value.searchRadius(), value.defaultZone()));
            }

            @Override public List<Team> teams(String authorization) {
                return List.of(new Team(TEAM.id(), TEAM.displayName()));
            }

            @Override public Profile register(Registration input) { throw readOnly(); }
            @Override public void changePassword(String authorization, PasswordUpdate input) { throw readOnly(); }
            @Override public Profile administer(String authorization, UUID id, AccountUpdate input) { throw readOnly(); }
            @Override public Profile suspension(String authorization, UUID id, SuspensionUpdate input) { throw readOnly(); }
        };
    }

    @Bean
    PlatformStatus previewPlatform() {
        // One degraded and one unavailable row keep every badge visible in the preview.
        return () -> new PlatformStatus.Report(List.of(
                new PlatformStatus.Service("Discovery", 1, 1, "1 of 1 reporting"),
                new PlatformStatus.Service("Gateway", 1, 1, "1 of 1 reporting"),
                new PlatformStatus.Service("Frontend", 1, 1, "1 of 1 reporting"),
                new PlatformStatus.Service("Identity", 1, 1, "1 of 1 reporting"),
                new PlatformStatus.Service("Assets", 1, 2, "1 of 2 reporting"),
                new PlatformStatus.Service("Incidents", 1, 1, "1 of 1 reporting"),
                new PlatformStatus.Service("Photos", 0, 1, "0 of 1 reporting")),
                null, "http://127.0.0.1:3000/d/urbanfix-technical", "http://127.0.0.1:3000/d/urbanfix-business");
    }

    @Bean
    InventoryUiClient previewInventory() {
        return new InventoryUiClient() {
            @Override public long registeredCount(String authorization) { return CHARGERS.size(); }

            @Override public ApiPage<ChargerView> search(String zone, Double lat, Double lon, int radius, int page,
                                                         String query, String connector, BigDecimal minPower, BigDecimal maxPrice) {
                return page(CHARGERS.stream().filter(charger -> matches(zone, charger.zone()))
                        .filter(charger -> nearby(lat, lon, radius, charger.latitude(), charger.longitude()))
                        .filter(charger -> query == null || (charger.name() + " " + charger.address() + " " + charger.zone())
                                .toLowerCase(java.util.Locale.ROOT).contains(query.strip().toLowerCase(java.util.Locale.ROOT)))
                        .filter(charger -> matches(connector, charger.connector()))
                        .filter(charger -> minPower == null || charger.powerKw().compareTo(minPower) >= 0)
                        .filter(charger -> maxPrice == null || charger.pricePerKwh().compareTo(maxPrice) <= 0)
                        .toList(), page, 20);
            }

            @Override public ChargerView charger(UUID id) {
                return CHARGERS.stream().filter(charger -> charger.id().equals(id)).findFirst().orElseThrow(PreviewFixtures::missing);
            }

            @Override public ApiPage<ChargerView> owned(String authorization, int page) { return page(CHARGERS, page, 20); }
            @Override public ChargerView create(String authorization, ChargerInput input) { throw readOnly(); }
            @Override public ChargerView update(String authorization, UUID id, ChargerInput input) { throw readOnly(); }
        };
    }

    @Bean
    AssetCatalogClient previewCatalog() {
        return new AssetCatalogClient() {
            @Override public List<Category> categories() { return List.of(new Category(CATEGORY, "EV chargers")); }
            @Override public List<FaultType> faults(String category) { return CATEGORY.equals(category) ? FAULTS : List.of(); }
            @Override public Category saveCategory(String authorization, String code, CatalogEntry input) { throw readOnly(); }
            @Override public FaultType saveFault(String authorization, String category, String code, CatalogEntry input) { throw readOnly(); }
        };
    }

    @Bean
    IncidentUiClient previewIncidents() {
        return new PreviewIncidents(this::viewer);
    }

    private Profile viewer(String authorization) {
        return profiles.values().stream().filter(profile -> (BEARER + profile.id()).equals(authorization))
                .findFirst().orElseThrow(PreviewFixtures::denied);
    }

    private static Profile profile(int number, String login, String name, Role role, UUID operator) {
        return new Profile(id(number), name, login + "@preview.urbanfix.test", null, role, operator, false,
                Theme.SYSTEM, true, 2500, null);
    }

    private static ChargerView station(int number, String name, String address, String zone, double lat, double lon, int power) {
        return new ChargerView(id(number), OPERATOR.id(), name, address + ", Castelo Branco", zone, lat, lon,
                CATEGORY, power > 22 ? "CCS Combo 2" : "Type 2", BigDecimal.valueOf(power),
                new BigDecimal(power > 22 ? "0.41" : "0.29"), true);
    }

    private static IncidentCard incident(int index, State state, int faultIndex, int severity, int days) {
        var station = CHARGERS.get(index);
        var fault = FAULTS.get(faultIndex);
        int reports = severity == 0 ? 0 : severity + 1;
        int zoneWeight = station.zone().equals("Centro") ? 5 : 0;
        var points = new PriorityBreakdown(severity * 20L, reports * 2L, days, zoneWeight);
        return new IncidentCard(id(21 + index), station.id(), OPERATOR.id(),
                hasTeam(state) ? TEAM.id() : null, station.name(), CATEGORY, fault.code(), fault.label(), station.zone(),
                station.latitude(), station.longitude(), state, TODAY.minus(days, ChronoUnit.DAYS),
                severity, reports, Math.max(0, severity - 1), points.severity() + points.reports() + points.age() + points.zone(), points);
    }

    private static boolean hasTeam(State state) {
        return switch (state) {
            case ASSIGNED, IN_PROGRESS, RESOLVED, CLOSED -> true;
            default -> false;
        };
    }

    private static UUID id(int number) {
        return new UUID(0x1234000000004000L, Long.MIN_VALUE + number);
    }

    private static boolean matches(String filter, String label) {
        return filter == null || filter.isBlank() || label.equalsIgnoreCase(filter.strip());
    }

    private static boolean nearby(Double lat, Double lon, int radius, double stationLat, double stationLon) {
        if (lat == null || lon == null) return true;
        double north = (lat - stationLat) * 111_195;
        double east = (lon - stationLon) * 111_195 * Math.cos(Math.toRadians(lat));
        return Math.hypot(north, east) <= radius;
    }

    private static <T> ApiPage<T> page(List<T> items, int page, int size) {
        ApiPage.validate(page, size);
        int start = Math.min(page * size, items.size());
        return new ApiPage<>(items.subList(start, Math.min(start + size, items.size())), page, size, items.size());
    }

    private static ResponseStatusException missing() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static ResponseStatusException readOnly() {
        return new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED, "This action requires the functional stack.");
    }

    private static FeignException denied() {
        return new FeignException.Unauthorized("Unknown preview account",
                Request.create(Request.HttpMethod.GET, "http://127.0.0.1", Map.of(), null, null, null),
                null, Map.of());
    }

    private record PreviewIncidents(Function<String, Profile> viewer) implements IncidentUiClient {
        private static final List<State> PROGRESSION = List.of(State.NEW, State.VALIDATED, State.ASSIGNED,
                State.IN_PROGRESS, State.RESOLVED, State.CLOSED);
        private static final List<ComplaintView> COMPLAINTS = List.of(
                complaint(0, ComplaintStatus.OPEN, "The connector housing looks loose. Could the report include a safety note?", null),
                complaint(1, ComplaintStatus.UPHELD, "The repair update was posted before the station was checked.", "The incident history now records the follow-up inspection."),
                complaint(2, ComplaintStatus.DISMISSED, "I believe the charger was removed.", "The station still appears in the operator’s inventory."));
        private static final Map<UUID, java.util.Set<Long>> READ = new ConcurrentHashMap<>();

        @Override
        public ApiPage<IncidentCard> list(String authorization, String zone, State state, Double lat, Double lon,
                                          int radius, boolean priority, int page, Severity severity, UUID asset, CitizenScope scope, int size) {
            var profile = viewer.apply(authorization);
            Comparator<IncidentCard> byDate = Comparator.comparing(IncidentCard::createdAt).reversed().thenComparing(IncidentCard::id);
            Comparator<IncidentCard> order = priority
                    ? Comparator.comparingDouble(IncidentCard::priority).reversed().thenComparing(byDate) : byDate;
            var items = CARDS.stream()
                    .filter(card -> visibleTo(profile, card))
                    .filter(card -> asset == null || asset.equals(card.assetId()))
                    .filter(card -> scope != CitizenScope.CONFIRMED || card.confirmationCount() > 0)
                    .filter(card -> matches(zone, card.zone()) && (state == null || state == card.state()))
                    .filter(card -> nearby(lat, lon, radius, card.latitude(), card.longitude()))
                    .filter(card -> !priority || active(card.state()))
                    .filter(card -> severity == null || severity.level() == card.severityLevel())
                    .sorted(order).toList();
            return page(items, page, size);
        }

        @Override
        public Map<UUID, ChargerFaultStatus> networkFaults(String authorization, List<UUID> assets) {
            viewer.apply(authorization);
            return assets.stream().distinct().collect(Collectors.toMap(Function.identity(), asset -> CARDS.stream()
                    .filter(card -> card.assetId().equals(asset) && active(card.state()))
                    .map(card -> card.state() == State.IN_PROGRESS ? ChargerFaultStatus.REPAIR
                            : card.severityLevel() == 3 ? ChargerFaultStatus.URGENT : ChargerFaultStatus.REPORTED)
                    .max(Comparator.naturalOrder()).orElse(ChargerFaultStatus.HEALTHY)));
        }

        @Override
        public IncidentDetails details(String authorization, UUID id) {
            var profile = viewer.apply(authorization);
            var card = CARDS.stream().filter(item -> item.id().equals(id) && visibleTo(profile, item))
                    .findFirst().orElseThrow(PreviewFixtures::missing);
            int index = CARDS.indexOf(card);
            var severity = card.severityLevel() == 0 ? Severity.LOW : Severity.values()[card.severityLevel() - 1];
            ReportStatus status = switch (card.state()) {
                case NEW -> ReportStatus.PENDING;
                case REJECTED -> ReportStatus.REJECTED;
                default -> ReportStatus.ACCEPTED;
            };
            String description = switch (card.faultCode()) {
                case "DISPLAY" -> "The screen stays blank after I plug in. The adjacent charging bay works.";
                case "PAYMENT" -> "The terminal declined two cards before a session could start.";
                default -> "The connector housing is cracked and the latch no longer clicks into place.";
            };
            int count = Math.max(1, card.reportCount());
            var reports = java.util.stream.IntStream.range(0, count).mapToObj(number ->
                    new ReportView(id(400 + index * 10 + number), CITIZEN.id(),
                            number == 0 ? description : "I observed the same symptom later that afternoon.",
                            severity, status, card.latitude(), card.longitude(),
                            card.createdAt().plus(number, ChronoUnit.MINUTES), List.of(id(700 + index * 10 + number)))).toList();
            boolean repaired = card.state() == State.RESOLVED || card.state() == State.CLOSED;
            return new IncidentDetails(card, false, reports, history(card), repaired ? id(800 + index) : null,
                    transitions(profile.role(), card.state()));
        }

        @Override public ResponseEntity<byte[]> media(String authorization, UUID id, boolean thumbnail) {
            var profile = viewer.apply(authorization);
            for (var card : CARDS) {
                if (!visibleTo(profile, card)) continue;
                int index = CARDS.indexOf(card);
                String name = switch (card.faultCode()) {
                    case "DISPLAY" -> "screen";
                    case "PAYMENT" -> "repaired-station";
                    default -> "socket";
                };
                if (id.equals(id(800 + index)) && (card.state() == State.RESOLVED || card.state() == State.CLOSED)) {
                    return evidence("socket".equals(name) ? "repaired-socket" : "repaired-station", thumbnail);
                }
                for (int photo = 0; photo < Math.max(1, card.reportCount()); photo++) {
                    if (id.equals(id(700 + index * 10 + photo))) {
                        return evidence(photo > 0 && "socket".equals(name) ? "casing" : name, thumbnail);
                    }
                }
            }
            throw missing();
        }

        @Override public ApiPage<ComplaintView> complaints(String authorization, ComplaintStatus status, int page) {
            return page(COMPLAINTS.stream().filter(item -> status == null || status == item.status()).toList(), page, 20);
        }

        @Override public ApiPage<AbuseFlagView> abuseFlags(String authorization, int page, int size) {
            var flag = new AbuseFlagView(id(99), id(460), CARDS.get(6).id(), CITIZEN.id(), MODERATOR.id(),
                    "Repeated submissions did not contain evidence of a charger fault.", AbuseFlagStatus.OPEN, null,
                    TODAY.minus(2, ChronoUnit.DAYS), null);
            return page(List.of(flag), page, size);
        }

        @Override public ApiPage<NotificationView> notifications(String authorization, int page, boolean unread, int size) {
            var seen = READ.getOrDefault(viewer.apply(authorization).id(), java.util.Set.of());
            var items = List.of(
                    new NotificationView(1, id(24), State.IN_PROGRESS, null, "A technician has started work at Estação Ferroviária.",
                            seen.contains(1L), TODAY.minus(4, ChronoUnit.HOURS)),
                    new NotificationView(2, id(25), State.RESOLVED, null, "The payment terminal at Campus da Talagueira was repaired.",
                            seen.contains(2L), TODAY.minus(1, ChronoUnit.DAYS)),
                    new NotificationView(3, id(26), State.CLOSED, null, "The repair at Parque da Cruz de Montalvão was checked and closed.",
                            true, TODAY.minus(3, ChronoUnit.DAYS)),
                    new NotificationView(4, id(22), null, ComplaintStatus.UPHELD, "The incident history now records the follow-up inspection.",
                            true, TODAY.minus(4, ChronoUnit.DAYS)));
            return page(items.stream().filter(item -> !unread || !item.read()).toList(), page, size);
        }

        @Override public Reputation reputation(String authorization) { return new Reputation(7, 8, 1); }

        @Override public Statistics statistics(String authorization) {
            var states = Arrays.stream(State.values())
                    .map(state -> new Count(state.label(), CARDS.stream().filter(card -> card.state() == state).count())).toList();
            var zones = CARDS.stream().collect(Collectors.groupingBy(IncidentCard::zone, java.util.TreeMap::new, Collectors.counting()));
            return new Statistics(states, List.of(new Count("EV chargers", CARDS.size())),
                    zones.entrySet().stream().map(zone -> new Count(zone.getKey(), zone.getValue())).toList(),
                    6.0, CARDS.stream().map(card -> new HeatPoint(card.latitude(), card.longitude(), 1)).toList(),
                    List.of(new Count("Damaged connector", 2), new Count("Blank display", 2)),
                    List.of(), CARDS.stream().collect(Collectors.groupingBy(card -> card.createdAt()
                    .atZone(java.time.ZoneId.of("Europe/Lisbon")).toLocalDate()
                    .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)).toString(),
                    java.util.TreeMap::new, Collectors.counting()))
                    .entrySet().stream().map(week -> new Count(week.getKey(), week.getValue())).toList());
        }

        @Override public AnalyticsDashboard dashboard(String authorization, AnalyticsFilter filter) {
            var tz = java.time.ZoneId.of("Europe/Lisbon");
            var today = java.time.LocalDate.now(tz);
            var start = today.minusDays(filter.days() - 1);
            var cards = CARDS.stream()
                    .filter(card -> !card.createdAt().atZone(tz).toLocalDate().isBefore(start))
                    .filter(card -> filter.state() == null || filter.state() == card.state())
                    .filter(card -> filter.severityLevel() == null || filter.severityLevel() == card.severityLevel())
                    .filter(card -> matches(filter.zone(), card.zone()) && matches(filter.category(), card.category()))
                    .filter(card -> matches(filter.fault(), card.faultLabel()) && matches(filter.charger(), card.assetName()))
                    .filter(card -> card.state() != State.REJECTED || (filter.fault() == null && filter.charger() == null))
                    .filter(card -> filter.subset() == null || active(card.state()))
                    .filter(card -> filter.subset() != IncidentSubset.HIGH_SEVERITY_ACTIVE || card.severityLevel() == 3)
                    .toList();
            var transitions = cards.stream().flatMap(card -> history(card).stream()).toList();
            var trend = start.datesUntil(today.plusDays(1)).map(day -> new IncidentDay(day,
                    cards.stream().filter(card -> card.createdAt().atZone(tz).toLocalDate().equals(day)).count(),
                    transitions.stream().filter(item -> item.nextState() == State.RESOLVED
                            && item.occurredAt().atZone(tz).toLocalDate().equals(day)).count(),
                    transitions.stream().filter(item -> item.nextState() == State.CLOSED
                            && item.occurredAt().atZone(tz).toLocalDate().equals(day)).count(),
                    cards.stream().filter(card -> !card.createdAt().atZone(tz).toLocalDate().isAfter(day)).count()
                    - transitions.stream().filter(item -> (item.nextState() == State.RESOLVED || item.nextState() == State.REJECTED)
                            && !item.occurredAt().atZone(tz).toLocalDate().isAfter(day)).count())).toList();
            long resolved = cards.stream().filter(card -> card.state() == State.RESOLVED).count();
            long closed = cards.stream().filter(card -> card.state() == State.CLOSED).count();
            var totals = new AnalyticsTotals(cards.size(), cards.stream().filter(card -> active(card.state())).count(),
                    resolved, closed, cards.stream().filter(card -> active(card.state()) && card.severityLevel() == 3).count(),
                    resolved + closed > 0 ? 8.0 * 3600 : null);
            var visible = cards.stream().filter(card -> card.state() != State.REJECTED).toList();
            return new AnalyticsDashboard(totals, buckets(cards, card -> card.state().name()),
                    buckets(cards, card -> String.valueOf(card.severityLevel())), buckets(cards, IncidentCard::zone),
                    buckets(cards, IncidentCard::category),
                    buckets(visible, IncidentCard::faultLabel).stream().filter(row -> row.value() > 1).toList(),
                    buckets(visible, IncidentCard::assetName).stream().filter(row -> row.value() > 1).toList(),
                    trend, visible.stream().map(card -> new HeatPoint(card.latitude(), card.longitude(), 1)).toList(),
                    cards.stream().sorted(java.util.Comparator.comparingDouble(IncidentCard::priority).reversed())
                            .skip(filter.page() * 12L).limit(12).map(card -> new AnalyticsIncident(card.id(), card.assetName(),
                                    card.faultLabel(), card.zone(), card.state(), card.severityLevel(), card.priority())).toList(), 1);
        }

        private static List<Count> buckets(List<IncidentCard> cards, java.util.function.Function<IncidentCard, String> key) {
            return cards.stream().collect(Collectors.groupingBy(key, Collectors.counting())).entrySet().stream()
                    .map(item -> new Count(item.getKey(), item.getValue()))
                    .sorted(java.util.Comparator.comparingLong(Count::value).reversed().thenComparing(Count::label)).toList();
        }

        @Override public PriorityWeights weights(String authorization) { return new PriorityWeights(20, 2, 1); }
        @Override public List<ZoneWeight> zoneWeights(String authorization) { return List.of(new ZoneWeight("Centro", 5)); }
        @Override public ReportReceipt report(String authorization, Submission input) { throw readOnly(); }
        @Override public void confirm(String authorization, UUID id) { throw readOnly(); }
        @Override public void change(String authorization, UUID id, Change input) { throw readOnly(); }
        @Override public void moderate(String authorization, UUID id, UUID report, ReportDecision input) { throw readOnly(); }
        @Override public UUID flagAbusiveReporter(String authorization, UUID id, UUID report, AbuseFlagInput input) { throw readOnly(); }
        @Override public void reviewAbuseFlag(String authorization, UUID id) { throw readOnly(); }
        @Override public void visibility(String authorization, UUID id, boolean hidden) { throw readOnly(); }
        @Override public UUID complain(String authorization, UUID id, ComplaintInput input) { throw readOnly(); }
        @Override public void decide(String authorization, UUID id, ComplaintDecision input) { throw readOnly(); }
        @Override public void read(String authorization, long id) {
            READ.computeIfAbsent(viewer.apply(authorization).id(), user -> ConcurrentHashMap.newKeySet()).add(id);
        }
        @Override public void readAll(String authorization) {
            READ.computeIfAbsent(viewer.apply(authorization).id(), user -> ConcurrentHashMap.newKeySet()).addAll(List.of(1L, 2L));
        }
        @Override
        public List<PriorityPreview> previewPriorities(String authorization, PriorityWeights proposed) {
            viewer.apply(authorization);
            Comparator<IncidentCard> ties = Comparator.comparing(IncidentCard::createdAt).thenComparing(IncidentCard::id);
            var current = CARDS.stream().filter(card -> active(card.state()))
                    .sorted(Comparator.comparingDouble(IncidentCard::priority).reversed().thenComparing(ties)).toList();
            java.util.function.ToLongFunction<IncidentCard> score = card ->
                    card.severityLevel() * proposed.severity() + card.reportCount() * proposed.reports()
                    + ChronoUnit.DAYS.between(card.createdAt(), TODAY) * proposed.agePerDay()
                    + card.priorityBreakdown().zone();
            var planned = current.stream().sorted(Comparator.comparingLong(score).reversed().thenComparing(ties)).toList();
            return java.util.stream.IntStream.range(0, Math.min(planned.size(), 12)).mapToObj(index -> {
                var card = planned.get(index);
                return new PriorityPreview(card.id(), card.assetName(), card.faultLabel(), card.zone(),
                        (long) card.priority(), score.applyAsLong(card), current.indexOf(card) + 1L, index + 1L);
            }).toList();
        }

        @Override public void weights(String authorization, PriorityWeights input) { throw readOnly(); }
        @Override public void zoneWeight(String authorization, ZoneWeight input) { throw readOnly(); }

        private static boolean active(State state) {
            return switch (state) {
                case NEW, VALIDATED, ASSIGNED, IN_PROGRESS -> true;
                default -> false;
            };
        }

        private static boolean visibleTo(Profile viewer, IncidentCard card) {
            return switch (viewer.role()) {
                case CITIZEN -> card.state() != State.REJECTED;
                case TECHNICAL_TEAM -> viewer.id().equals(card.teamId());
                case ASSET_OPERATOR -> viewer.id().equals(card.operatorId());
                default -> true;
            };
        }

        private static List<Transition> history(IncidentCard card) {
            if (card.state() == State.REJECTED) {
                return List.of(new Transition(MODERATOR.id(), State.NEW, State.REJECTED,
                        "The evidence did not identify a charger fault.", card.createdAt().plusSeconds(3600)));
            }
            return java.util.stream.IntStream.rangeClosed(1, PROGRESSION.indexOf(card.state())).mapToObj(step -> {
                State next = PROGRESSION.get(step);
                Profile actor = switch (next) {
                    case VALIDATED -> MODERATOR;
                    case ASSIGNED, CLOSED -> OPERATOR;
                    default -> TEAM;
                };
                String reason = switch (next) {
                    case VALIDATED -> "Evidence reviewed and fault verified.";
                    case ASSIGNED -> "Scheduled for the local maintenance team.";
                    case IN_PROGRESS -> "Technician arrived and isolated the charging bay.";
                    case RESOLVED -> "Replaced the damaged part and confirmed a charging session.";
                    default -> "Repair evidence checked and incident closed.";
                };
                return new Transition(actor.id(), PROGRESSION.get(step - 1), next, reason,
                        card.createdAt().plus(step * 2L, ChronoUnit.HOURS));
            }).toList();
        }

        private static List<State> transitions(Role role, State state) {
            return switch (role) {
                case MODERATOR -> state == State.NEW ? List.of(State.VALIDATED, State.REJECTED)
                        : active(state) ? List.of(State.REJECTED) : List.of();
                case ASSET_OPERATOR -> switch (state) {
                    case VALIDATED -> List.of(State.ASSIGNED);
                    case RESOLVED -> List.of(State.CLOSED);
                    default -> List.of();
                };
                case TECHNICAL_TEAM -> switch (state) {
                    case ASSIGNED -> List.of(State.IN_PROGRESS);
                    case IN_PROGRESS -> List.of(State.RESOLVED);
                    default -> List.of();
                };
                default -> List.of();
            };
        }

        private static ComplaintView complaint(int index, ComplaintStatus status, String reason, String decision) {
            return new ComplaintView(id(90 + index), CARDS.get(index).id(), null, CITIZEN.id(),
                    reason, status, decision, TODAY.minus(index, ChronoUnit.DAYS));
        }

        private static ResponseEntity<byte[]> evidence(String name, boolean thumbnail) {
            var file = java.nio.file.Path.of("../scripts/demo-evidence", name + (thumbnail ? "-thumb.png" : ".jpg"));
            var type = thumbnail ? org.springframework.http.MediaType.IMAGE_PNG : org.springframework.http.MediaType.IMAGE_JPEG;
            try {
                return ResponseEntity.ok().contentType(type).body(java.nio.file.Files.readAllBytes(file));
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        }
    }
}
