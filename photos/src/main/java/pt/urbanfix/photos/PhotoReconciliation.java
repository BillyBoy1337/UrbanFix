package pt.urbanfix.photos;

import java.util.UUID;

import feign.FeignException;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;

import pt.urbanfix.shared.InternalAccess;

import static pt.urbanfix.shared.PhotoContracts.INTERNAL_HEADER;

@Component
class PhotoReconciliation {
    private final PhotoStore store;
    private final References references;
    private final InternalAccess internal;

    PhotoReconciliation(PhotoStore store, References references, InternalAccess internal) {
        this.store = store;
        this.references = references;
        this.internal = internal;
    }

    @Scheduled(fixedDelayString = "${urbanfix.photos.reconcile-delay:PT10M}", initialDelayString = "PT30S")
    void reconcile() {
        for (UUID batch : store.abandonedCandidates()) {
            try {
                store.reconcile(batch, references.linked(internal.credential(), batch));
            } catch (FeignException unavailable) {
                LoggerFactory.getLogger(PhotoReconciliation.class).warn(
                        "Photo reconciliation deferred while the Incidents service is unavailable.");
                return;
            }
        }
    }

    @FeignClient(name = "incidents", contextId = "photoReferences", fallbackFactory = ReferencesUnavailableFactory.class)
    interface References {
        @GetMapping("/internal/incidents/photo-batches/{id}")
        boolean linked(@RequestHeader(INTERNAL_HEADER) String credential, @PathVariable UUID id);
    }

    @org.springframework.stereotype.Component
    static class ReferencesUnavailableFactory implements FallbackFactory<References> {
        @Override
        public References create(Throwable cause) {
            // A failed reference check must retain an orphan candidate; deleting it could lose a live report photo.
            return (credential, batch) -> true;
        }
    }
}
