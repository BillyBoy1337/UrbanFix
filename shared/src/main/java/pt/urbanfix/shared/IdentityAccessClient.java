package pt.urbanfix.shared;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;

import pt.urbanfix.shared.AccountContracts.Profile;

@FeignClient(name = "identity", contextId = "identityAccess", fallbackFactory = IdentityAccessClient.UnavailableFactory.class)
public interface IdentityAccessClient {
    @GetMapping("/internal/identity/session")
    Profile session(@RequestHeader("Authorization") String authorization);

    final class UnavailableFactory implements FallbackFactory<IdentityAccessClient> {
        @Override
        public IdentityAccessClient create(Throwable cause) {
            return FeignUnavailableFallbacks.failClosed(IdentityAccessClient.class, "Identity authorization", cause);
        }
    }
}
