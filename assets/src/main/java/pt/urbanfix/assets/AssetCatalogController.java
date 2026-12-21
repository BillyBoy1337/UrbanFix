package pt.urbanfix.assets;

import java.util.List;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.Role;
import pt.urbanfix.shared.Actor;
import pt.urbanfix.shared.AssetContracts.CatalogEntry;
import pt.urbanfix.shared.AssetContracts.Category;
import pt.urbanfix.shared.AssetContracts.FaultType;

@RestController
@RequestMapping("/api/assets/catalog")
public class AssetCatalogController {
    private final JdbcClient database;

    AssetCatalogController(JdbcClient database) {
        this.database = database;
    }

    @GetMapping("/categories")
    public List<Category> categories() {
        return database.sql("SELECT code, label FROM asset_category ORDER BY label, code")
                .query(Category.class).list();
    }

    @GetMapping("/categories/{category}/faults")
    List<FaultType> faults(@PathVariable String category) {
        return database.sql("SELECT code, label FROM problem_type WHERE category = :category ORDER BY label, code")
                .param("category", category).query(FaultType.class).list();
    }

    @PutMapping("/categories/{code}")
    Category saveCategory(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                          @PathVariable String code, @Valid @RequestBody CatalogEntry entry) {
        Actor.require(principal, Role.ADMIN);
        validateCode(code);
        return database.sql("""
                INSERT INTO asset_category(code, label) VALUES (:code, :label)
                ON CONFLICT (code) DO UPDATE SET label=EXCLUDED.label RETURNING code, label
                """).param("code", code).param("label", entry.label().strip()).query(Category.class).single();
    }

    @PutMapping("/categories/{category}/faults/{code}")
    FaultType saveFault(@AuthenticationPrincipal OAuth2AuthenticatedPrincipal principal,
                        @PathVariable String category, @PathVariable String code,
                        @Valid @RequestBody CatalogEntry entry) {
        Actor.require(principal, Role.ADMIN);
        validateCode(code);
        if (!database.sql("SELECT EXISTS(SELECT 1 FROM asset_category WHERE code = :code)")
                .param("code", category).query(Boolean.class).single()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found.");
        }
        return database.sql("""
                INSERT INTO problem_type(category, code, label) VALUES (:category, :code, :label)
                ON CONFLICT (category, code) DO UPDATE SET label=EXCLUDED.label RETURNING code, label
                """).param("category", category).param("code", code).param("label", entry.label().strip())
                .query(FaultType.class).single();
    }

    private static void validateCode(String code) {
        if (!code.matches("[A-Z0-9_]{1,32}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use an uppercase code with up to 32 letters, digits or underscores.");
        }
    }
}
