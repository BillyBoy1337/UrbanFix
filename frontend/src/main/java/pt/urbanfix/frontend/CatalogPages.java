package pt.urbanfix.frontend;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pt.urbanfix.shared.AssetContracts.CatalogEntry;
import pt.urbanfix.shared.AssetContracts.FaultType;

@Controller
@RequestMapping("/admin/catalog")
class CatalogPages {
    private final AssetCatalogClient catalogue;

    CatalogPages(AssetCatalogClient catalogue) {
        this.catalogue = catalogue;
    }

    @GetMapping
    String catalogue(Model model) {
        model.addAttribute("catalogue", catalogue.categories().stream().map(category ->
                new CategoryDetails(category, catalogue.faults(category.code()))).toList());
        return "catalogue";
    }

    @PostMapping("/categories")
    String category(@RequestParam String code, @Valid @ModelAttribute CatalogEntry entry, BindingResult errors,
                    @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Enter a category label.");
        } else {
            catalogue.saveCategory(user.authorization(), normalize(code), entry);
            redirect.addFlashAttribute("success", "Category saved.");
        }
        return "redirect:/admin/catalog";
    }

    @PostMapping("/faults")
    String fault(@RequestParam String category, @RequestParam String code, @Valid @ModelAttribute CatalogEntry entry,
                 BindingResult errors, @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Enter a fault type label.");
        } else {
            catalogue.saveFault(user.authorization(), category, normalize(code), entry);
            redirect.addFlashAttribute("success", "Fault type saved.");
        }
        return "redirect:/admin/catalog";
    }

    private String normalize(String code) {
        return code.strip().toUpperCase(java.util.Locale.ROOT);
    }

    record CategoryDetails(AssetCatalogClient.Category category, List<FaultType> faults) {}
}
