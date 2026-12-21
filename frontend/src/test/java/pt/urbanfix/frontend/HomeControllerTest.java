package pt.urbanfix.frontend;

import java.util.List;

import feign.RetryableException;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HomeControllerTest {
    private final AssetCatalogClient catalog = mock(AssetCatalogClient.class);
    private final HttpServletResponse response = mock(HttpServletResponse.class);
    private final HomeController controller = new HomeController(catalog);
    private final ExtendedModelMap model = new ExtendedModelMap();

    @Test
    void rendersCategoriesReturnedByAssets() {
        var categories = List.of(new AssetCatalogClient.Category("EV_CHARGER", "EV chargers"));
        when(catalog.categories()).thenReturn(categories);

        assertThat(controller.home(model, response)).isEqualTo("home");
        assertThat(model.get("categories")).isEqualTo(categories);
    }

    @Test
    void reportsCatalogUnavailability() {
        when(catalog.categories()).thenThrow(mock(RetryableException.class));

        assertThat(controller.home(model, response)).isEqualTo("home");
        assertThat(model.get("catalogUnavailable")).isEqualTo(true);
        verify(response).setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
    }
}
