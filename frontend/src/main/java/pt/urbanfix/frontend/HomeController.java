package pt.urbanfix.frontend;

import feign.FeignException;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.server.ResponseStatusException;

@Controller
class HomeController {
    private final AssetCatalogClient catalog;

    HomeController(AssetCatalogClient catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/")
    String home(Model model, HttpServletResponse response) {
        try {
            model.addAttribute("categories", catalog.categories());
        } catch (FeignException | ResponseStatusException unavailable) {
            response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
            model.addAttribute("catalogUnavailable", true);
        }
        return "home";
    }
}
