package pt.urbanfix.frontend;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlatformMonitorTest {
    private final DiscoveryClient registry = mock(DiscoveryClient.class);
    private HttpServer ready;
    private HttpServer failing;

    @BeforeEach
    void services() throws IOException {
        ready = server(200);
        failing = server(503);
        when(registry.getInstances(any())).thenReturn(List.of(instance(ready)));
    }

    @AfterEach
    void stop() {
        ready.stop(0);
        failing.stop(0);
    }

    @Test
    void combinesReadinessReplicasAndPrometheusTargets() {
        when(registry.getInstances("assets")).thenReturn(List.of(instance(ready), instance(failing)));
        when(registry.getInstances("photos")).thenReturn(List.of());

        var report = monitor(url(ready), "http://127.0.0.1:3000/").current();

        assertThat(service(report, "Identity")).isEqualTo(new PlatformStatus.Service("Identity", 1, 1, "1 of 1 reporting"));
        assertThat(service(report, "Assets")).isEqualTo(new PlatformStatus.Service("Assets", 1, 2, "1 of 2 reporting"));
        assertThat(service(report, "Assets").availability()).isEqualTo(PlatformStatus.Availability.DEGRADED);
        assertThat(service(report, "Photos").availability()).isEqualTo(PlatformStatus.Availability.UNAVAILABLE);
        assertThat(report.metricsNote()).isNull();
        assertThat(report.technicalDashboard()).isEqualTo("http://127.0.0.1:3000/d/urbanfix-technical");
    }

    @Test
    void lightweightModeReportsReadinessWithoutMonitoringLinks() {
        var report = monitor("", "").current();

        assertThat(service(report, "Identity")).isEqualTo(new PlatformStatus.Service("Identity", 1, 1, "Not collected"));
        assertThat(report.metricsNote()).contains("do not run in this mode");
        assertThat(report.technicalDashboard()).isNull();
        assertThat(report.businessDashboard()).isNull();
    }

    @Test
    void anUnresponsivePrometheusIsNotReportedAsAServiceOutage() {
        var report = monitor(url(failing), "").current();

        assertThat(report.metricsNote()).contains("Prometheus is not responding");
        assertThat(report.services()).extracting(PlatformStatus.Service::metrics).containsOnly("Not collected");
        assertThat(service(report, "Gateway").availability()).isEqualTo(PlatformStatus.Availability.AVAILABLE);
    }

    private PlatformMonitor monitor(String prometheus, String grafana) {
        return new PlatformMonitor(registry, URI.create(url(ready) + "/eureka/"), 2, prometheus, grafana);
    }

    private static PlatformStatus.Service service(PlatformStatus.Report report, String name) {
        return report.services().stream().filter(service -> service.name().equals(name)).findFirst().orElseThrow();
    }

    private static ServiceInstance instance(HttpServer server) {
        return new DefaultServiceInstance("id", "service", "127.0.0.1", server.getAddress().getPort(), false);
    }

    private static String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static HttpServer server(int status) throws IOException {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/actuator/health/readiness", exchange -> {
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
        server.createContext("/api/v1/query", exchange -> {
            var body = """
                    {"status":"success","data":{"result":[
                      {"metric":{"service":"identity"},"value":[1,"1"]},
                      {"metric":{"service":"assets"},"value":[1,"1"]},
                      {"metric":{"service":"assets"},"value":[1,"0"]}]}}""".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        return server;
    }
}
