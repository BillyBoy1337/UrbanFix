package pt.urbanfix.frontend;

import java.nio.charset.StandardCharsets;
import java.util.List;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import pt.urbanfix.shared.AccountContracts.Credentials;
import pt.urbanfix.shared.IncidentContracts.CitizenScope;
import pt.urbanfix.shared.IncidentContracts.State;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Renders the real templates with fixture data, without the attributes that only the UI preview supplies. */
@SpringBootTest(classes = PageRenderingTest.Pages.class, properties = {"eureka.client.enabled=false",
        "spring.cloud.discovery.enabled=false", "spring.cloud.loadbalancer.enabled=false",
        "management.tracing.export.enabled=false"})
@ContextConfiguration(initializers = PageRenderingTest.WithoutPreviewAttributes.class)
class PageRenderingTest {
    @SpringBootConfiguration
    @Import(UiPreview.class)
    static class Pages {}

    static class WithoutPreviewAttributes implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.addBeanFactoryPostProcessor(factory ->
                    ((BeanDefinitionRegistry) factory).removeBeanDefinition("previewLabels"));
        }
    }

    @Autowired private WebApplicationContext context;
    @Autowired private IdentityUiClient identity;
    @MockitoBean private PlatformStatus platform;
    @MockitoSpyBean private InventoryUiClient inventory;
    private IncidentUiClient incidents;
    private MockMvc browser;

    @BeforeEach
    void browser() {
        incidents = context.getBean(IncidentUiClient.class);
        when(platform.current()).thenReturn(new PlatformStatus.Report(
                List.of(new PlatformStatus.Service("Assets", 1, 2, "1 of 2 reporting")), null,
                "http://grafana/d/urbanfix-technical", "http://grafana/d/urbanfix-business"));
        clearInvocations(platform);
        browser = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    void everyRoleCanOpenAnIncidentWithoutPreviewAttributes() throws Exception {
        for (String role : List.of("citizen", "operator", "moderator", "admin")) {
            for (var card : incidents.list(token(role), null, null, null, null, 2500, false, 0,
                    null, null, (CitizenScope) null, 20).items()) {
                assertThat(page(role, "/incidents/" + card.id())).contains("Charger location");
            }
        }
    }

    @Test
    void resolutionPhotoIsOptional() throws Exception {
        var active = incidents.list(token("team"), null, State.IN_PROGRESS, null, null, 2500, false, 0,
                null, null, null, 20).items().getFirst();
        var body = page("team", "/incidents/" + active.id());
        assertThat(body).contains("Resolution photo (optional").containsPattern("name=\"resolutionPhoto\"[^>]*>")
                .doesNotContainPattern("name=\"resolutionPhoto\"[^>]*required");
    }

    @Test
    void onlyAdministratorsSeeServiceStatus() throws Exception {
        for (String role : List.of("citizen", "operator", "team", "moderator")) {
            assertThat(page(role, "/overview")).doesNotContain("Service status", "urbanfix-technical");
        }
        verify(platform, never()).current();
        assertThat(page("admin", "/overview")).contains("Service status", "urbanfix-technical", "urbanfix-business", "Degraded");
    }

    @Test
    void administratorsStillSeeServiceStatusDuringAnOutage() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE)).when(inventory).registeredCount(any());
        try {
            assertThat(page("admin", "/admin/analytics")).contains("Unavailable");
            assertThat(page("admin", "/overview")).contains("Service status");
        } finally {
            reset(inventory);
        }
    }

    @Test
    void complaintOutcomesAppearAsNotifications() throws Exception {
        assertThat(page("citizen", "/notifications")).contains("Complaint upheld", "In progress");
    }

    private String page(String role, String path) throws Exception {
        return browser.perform(get(path).session(session(role))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String token(String role) {
        return "Bearer " + login(role).token();
    }

    private SessionUser login(String role) {
        var token = identity.login(new Credentials(role + "@preview.urbanfix.test", "preview-only"));
        return new SessionUser(token.profile().id(), token.profile().email(), token.accessToken());
    }

    private MockHttpSession session(String role) {
        var user = login(role);
        var granted = new SimpleGrantedAuthority("ROLE_" + identity.session(user.authorization()).role().name());
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(
                UsernamePasswordAuthenticationToken.authenticated(user, null, List.of(granted))));
        return session;
    }
}
