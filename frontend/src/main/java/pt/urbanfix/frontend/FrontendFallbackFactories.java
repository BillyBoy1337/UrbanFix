package pt.urbanfix.frontend;

import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import pt.urbanfix.shared.FeignUnavailableFallbacks;

final class FrontendFallbackFactories {
    private FrontendFallbackFactories() {}

    @Component
    static class AssetCatalog implements FallbackFactory<AssetCatalogClient> {
        @Override public AssetCatalogClient create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(AssetCatalogClient.class, "EV charger catalogue", cause);
        }
    }

    @Component
    static class Inventory implements FallbackFactory<InventoryUiClient> {
        @Override public InventoryUiClient create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(InventoryUiClient.class, "charger inventory", cause);
        }
    }

    @Component
    static class Identity implements FallbackFactory<IdentityUiClient> {
        @Override public IdentityUiClient create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(IdentityUiClient.class, "identity service", cause);
        }
    }

    @Component
    static class Incidents implements FallbackFactory<IncidentUiClient> {
        @Override public IncidentUiClient create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(IncidentUiClient.class, "incident service", cause);
        }
    }
}
