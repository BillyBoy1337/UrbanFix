package pt.urbanfix.incidents;

import java.util.List;
import java.util.UUID;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.AccountContracts.Team;
import pt.urbanfix.shared.AssetContracts.ChargerView;
import pt.urbanfix.shared.AssetContracts.FaultType;
import pt.urbanfix.shared.PhotoContracts.UploadBatch;
import pt.urbanfix.shared.PhotoContracts.UploadedBatch;
import pt.urbanfix.shared.FeignUnavailableFallbacks;

import static pt.urbanfix.shared.PhotoContracts.INTERNAL_HEADER;

final class ReportingClients {
    private ReportingClients() {}

    @FeignClient(name = "assets", contextId = "reportingAssets", fallbackFactory = AssetsUnavailableFactory.class)
    interface Assets {
        @GetMapping("/api/assets/{id}")
        ChargerView charger(@PathVariable UUID id);

        @GetMapping("/api/assets/catalog/categories/{category}/faults")
        List<FaultType> faultTypes(@PathVariable String category);
    }

    @FeignClient(name = "photos", contextId = "reportingPhotos", fallbackFactory = PhotosUnavailableFactory.class)
    interface Photos {
        @PostMapping("/internal/photos/batches")
        UploadedBatch save(@RequestHeader(INTERNAL_HEADER) String credential, @RequestBody UploadBatch batch);

        @GetMapping("/internal/photos/{id}")
        ResponseEntity<byte[]> read(@RequestHeader(INTERNAL_HEADER) String credential, @PathVariable UUID id,
                                    @RequestParam boolean thumbnail);
    }

    @FeignClient(name = "identity", contextId = "reportingTeams", fallbackFactory = TeamsUnavailableFactory.class)
    interface Teams {
        @GetMapping("/api/teams")
        List<Team> owned(@RequestHeader("Authorization") String authorization);
    }

    @Component
    static class AssetsUnavailableFactory implements FallbackFactory<Assets> {
        @Override public Assets create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(Assets.class, "EV charger catalogue", cause);
        }
    }

    @Component
    static class PhotosUnavailableFactory implements FallbackFactory<Photos> {
        @Override public Photos create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(Photos.class, "photo storage", cause);
        }
    }

    @Component
    static class TeamsUnavailableFactory implements FallbackFactory<Teams> {
        @Override public Teams create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(Teams.class, "team directory", cause);
        }
    }
}
