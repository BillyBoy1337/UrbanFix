package pt.urbanfix.frontend;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import feign.FeignException;
import feign.Request;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.PhotoContracts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class PageErrorsTest {
    private final ExtendedModelMap model = new ExtendedModelMap();
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @Test
    void conflictsExplainWhatChangedInsteadOfReportingAnOutage() {
        new PageErrors().dependencyFailure(conflict("{\"detail\":\"This complaint is unavailable or already reviewed.\"}"), response, model);
        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(model.get("message")).isEqualTo("This complaint is unavailable or already reviewed.");
    }

    @Test
    void unreadableConflictDetailsFallBackToASafeMessage() {
        for (String body : new String[] {"", "not json", "{\"detail\":\"<b>markup</b>\"}", "{\"detail\":7}"}) {
            new PageErrors().dependencyFailure(conflict(body), response, model);
            assertThat(model.get("message").toString()).startsWith("This item has changed");
        }
    }

    @Test
    void workflowConflictsKeepTheirOwnReason() throws Exception {
        var incidents = mock(IncidentUiClient.class);
        doThrow(conflict("{\"detail\":\"This status change is no longer available.\"}")).when(incidents).change(any(), any(), any());
        var redirect = new RedirectAttributesModelMap();
        new WorkflowPages(incidents).change(UUID.randomUUID(), State.CLOSED, null, "Checked", null, user(), redirect);
        assertThat(redirect.getFlashAttributes().get("error")).isEqualTo("This status change is no longer available.");
    }

    @Test
    void oversizedResolutionPhotosAreRejectedBeforeTheyAreSent() throws Exception {
        var incidents = mock(IncidentUiClient.class);
        var redirect = new RedirectAttributesModelMap();
        new WorkflowPages(incidents).change(UUID.randomUUID(), State.RESOLVED, null, "Repaired",
                new MockMultipartFile("resolutionPhoto", new byte[PhotoContracts.MAX_PHOTO_BYTES + 1]), user(), redirect);
        assertThat(redirect.getFlashAttributes().get("error").toString()).contains("5 MB");
        verifyNoInteractions(incidents);
    }

    private static SessionUser user() {
        return new SessionUser(UUID.randomUUID(), "team@urbanfix.test", "token");
    }

    private static FeignException conflict(String body) {
        var request = Request.create(Request.HttpMethod.PUT, "http://incidents", Map.of(), null, null, null);
        return new FeignException.Conflict("Conflict", request, body.getBytes(StandardCharsets.UTF_8), Map.of());
    }
}
