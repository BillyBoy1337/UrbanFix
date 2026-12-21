package pt.urbanfix.frontend;

import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;

/** Test classpath entry point used exclusively by scripts/start-ui-preview.sh. */
@TestConfiguration(proxyBeanMethods = false)
@EnableAutoConfiguration
@Import({BrowserSecurity.class, HomeController.class, AccountPages.class, InventoryPages.class,
        IncidentPages.class, WorkflowPages.class, CatalogPages.class, AnalyticsPages.class, OverviewPages.class, PageErrors.class, PreviewFixtures.class})
public class UiPreview {
    public static void main(String[] args) {
        var source = Path.of("src/main/resources").toAbsolutePath();
        if (!Files.isDirectory(source.resolve("templates"))) {
            throw new IllegalStateException("Start the UI preview from the frontend Maven module.");
        }
        var pidFile = Path.of(System.getProperty("urbanfix.preview.pid")).toAbsolutePath();
        var application = new SpringApplication(UiPreview.class);
        application.addListeners((ApplicationListener<ApplicationReadyEvent>) event -> {
            try {
                Files.writeString(pidFile, Long.toString(ProcessHandle.current().pid()));
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
            System.out.println("UrbanFix UI Preview · fictional data · http://127.0.0.1:8081/login");
        });
        application.run(
                "--server.address=127.0.0.1",
                "--server.port=8081",
                "--server.forward-headers-strategy=none",
                "--server.servlet.session.cookie.name=URBANFIX_PREVIEW_SESSION",
                "--server.servlet.session.cookie.secure=false",
                "--server.tomcat.threads.max=12",
                "--server.tomcat.threads.min-spare=2",
                "--eureka.client.enabled=false",
                "--spring.cloud.discovery.enabled=false",
                "--spring.cloud.loadbalancer.enabled=false",
                "--management.tracing.export.enabled=false",
                "--spring.thymeleaf.cache=false",
                "--spring.thymeleaf.prefix=" + source.resolve("templates").toUri(),
                "--spring.web.resources.static-locations=" + source.resolve("static").toUri(),
                "--spring.web.resources.cache.cachecontrol.no-store=true",
                "--spring.jmx.enabled=false");
    }
}
