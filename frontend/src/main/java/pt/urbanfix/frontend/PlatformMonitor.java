package pt.urbanfix.frontend;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Combines the Eureka registry, each instance's readiness endpoint and Prometheus. The calls stay on the internal
 * network, and only counts reach the page.
 */
@Component
class PlatformMonitor implements PlatformStatus {
    private static final List<String> SERVICES = List.of("gateway", "frontend", "identity", "assets", "incidents", "photos");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration CACHE = Duration.ofSeconds(5);

    private final DiscoveryClient registry;
    private final URI discovery;
    private final int assetReplicas;
    private final String prometheus;
    private final String grafana;
    private final RestClient http;
    private Report cached;
    private long cachedAt;

    @Autowired
    PlatformMonitor(DiscoveryClient registry,
                    @Value("${eureka.client.service-url.defaultZone}") URI eureka,
                    @Value("${urbanfix.monitoring.assets-replicas:1}") int assetReplicas,
                    @Value("${urbanfix.monitoring.prometheus-url:}") String prometheus,
                    @Value("${urbanfix.monitoring.grafana-url:}") String grafana) {
        this.registry = registry;
        this.discovery = eureka.resolve("/");
        this.assetReplicas = assetReplicas;
        this.prometheus = base(prometheus);
        this.grafana = base(grafana);
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build());
        factory.setReadTimeout(Duration.ofSeconds(2));
        http = RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public synchronized Report current() {
        if (cached == null || System.nanoTime() - cachedAt > CACHE.toNanos()) {
            cached = inspect();
            cachedAt = System.nanoTime();
        }
        return cached;
    }

    private Report inspect() {
        var probes = new ArrayList<Probe>();
        probes.add(new Probe("discovery", discovery));
        for (String service : SERVICES) {
            registry.getInstances(service).forEach(instance -> probes.add(new Probe(service, instance.getUri())));
        }
        var tasks = new ArrayList<Callable<Object>>();
        probes.forEach(probe -> tasks.add(() -> ready(probe.address())));
        tasks.add(this::scrapedTargets);

        var ready = new HashMap<String, Integer>();
        Map<String, Targets> targets = null;
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = executor.invokeAll(tasks, 3, TimeUnit.SECONDS);
            for (int index = 0; index < probes.size(); index++) {
                if (Boolean.TRUE.equals(value(results.get(index)))) ready.merge(probes.get(index).service(), 1, Integer::sum);
            }
            @SuppressWarnings("unchecked")
            var scraped = (Map<String, Targets>) value(results.getLast());
            targets = scraped;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }

        var services = new ArrayList<Service>();
        for (String service : List.of("discovery", "gateway", "frontend", "identity", "assets", "incidents", "photos")) {
            var target = targets == null ? null : targets.getOrDefault(service, new Targets(0, 0));
            services.add(new Service(Character.toUpperCase(service.charAt(0)) + service.substring(1),
                    ready.getOrDefault(service, 0), service.equals("assets") ? assetReplicas : 1,
                    target == null ? "Not collected" : target.up() + " of " + target.total() + " reporting"));
        }
        String note = prometheus == null ? "Prometheus and Grafana do not run in this mode. Availability comes from service readiness checks."
                : targets == null ? "Prometheus is not responding. Availability comes from service readiness checks." : null;
        return new Report(List.copyOf(services), note, grafana == null ? null : grafana + "/d/urbanfix-technical",
                grafana == null ? null : grafana + "/d/urbanfix-business");
    }

    private boolean ready(URI address) {
        try {
            return http.get().uri(address.resolve("/actuator/health/readiness")).retrieve()
                    .toBodilessEntity().getStatusCode().is2xxSuccessful();
        } catch (RestClientException unavailable) {
            return false;
        }
    }

    /** Returns null when Prometheus is not configured or cannot answer. */
    private Map<String, Targets> scrapedTargets() {
        if (prometheus == null) return null;
        try {
            var body = JSON.readTree(http.get().uri(prometheus + "/api/v1/query?query={query}", "up{job=\"urbanfix\"}")
                    .retrieve().body(String.class));
            var targets = new HashMap<String, Targets>();
            for (var sample : body.path("data").path("result")) {
                int up = "1".equals(sample.path("value").path(1).asString("0")) ? 1 : 0;
                targets.merge(sample.path("metric").path("service").asString(""), new Targets(up, 1),
                        (left, right) -> new Targets(left.up() + right.up(), left.total() + right.total()));
            }
            return targets;
        } catch (RestClientException | JacksonException unavailable) {
            LoggerFactory.getLogger(PlatformMonitor.class).debug("Prometheus query failed", unavailable);
            return null;
        }
    }

    private static Object value(Future<?> result) throws InterruptedException {
        try {
            return result.get();
        } catch (ExecutionException | CancellationException incomplete) {
            return null;
        }
    }

    private static String base(String url) {
        return url == null || url.isBlank() ? null : url.strip().replaceAll("/+$", "");
    }

    private record Probe(String service, URI address) {}

    private record Targets(int up, int total) {}
}
