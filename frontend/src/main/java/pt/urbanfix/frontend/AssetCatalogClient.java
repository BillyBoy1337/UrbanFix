package pt.urbanfix.frontend;

import java.util.List;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

import pt.urbanfix.shared.AssetContracts.CatalogEntry;
import pt.urbanfix.shared.AssetContracts.FaultType;

@FeignClient(name = "assets", contextId = "assetCatalog", fallbackFactory = FrontendFallbackFactories.AssetCatalog.class)
interface AssetCatalogClient {
    @GetMapping("/api/assets/catalog/categories")
    List<Category> categories();

    @GetMapping("/api/assets/catalog/categories/{category}/faults")
    List<FaultType> faults(@PathVariable String category);

    @PutMapping("/api/assets/catalog/categories/{category}")
    Category saveCategory(@RequestHeader("Authorization") String authorization, @PathVariable String category,
                          @RequestBody CatalogEntry input);

    @PutMapping("/api/assets/catalog/categories/{category}/faults/{code}")
    FaultType saveFault(@RequestHeader("Authorization") String authorization, @PathVariable String category,
                         @PathVariable String code, @RequestBody CatalogEntry input);

    record Category(String code, String label) {}
}
