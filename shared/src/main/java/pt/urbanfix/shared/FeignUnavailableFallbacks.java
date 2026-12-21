package pt.urbanfix.shared;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.function.Predicate;

import feign.FeignException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Fail-closed fallback for operations that cannot safely return cached or synthetic data. */
public final class FeignUnavailableFallbacks {
    private static final Logger LOG = LoggerFactory.getLogger(FeignUnavailableFallbacks.class);

    private FeignUnavailableFallbacks() {}

    public static <T> T failClosed(Class<T> clientType, String dependency, Throwable cause) {
        InvocationHandler unavailable = (proxy, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> "Unavailable " + dependency + " client fallback";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                };
            }
            FeignException clientFailure = findClientFailure(cause);
            if (clientFailure != null) {
                throw clientFailure;
            }
            // Keep the real cause visible. Callers only see a generic 503.
            LOG.warn("{}.{} failed closed: {}", clientType.getSimpleName(), method.getName(), rootCause(cause));
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    dependency + " is temporarily unavailable. Please retry shortly.", cause);
        };
        Object fallback = Proxy.newProxyInstance(clientType.getClassLoader(), new Class<?>[]{clientType}, unavailable);
        return clientType.cast(fallback);
    }

    private static String rootCause(Throwable failure) {
        if (failure == null) return "unknown";
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String outer = failure.getClass().getSimpleName();
        // HTTP failure messages can contain a response body, so log only their status.
        String detail = root instanceof FeignException feign ? "HTTP " + feign.status() : root.getMessage();
        return root == failure ? outer + ": " + detail
                : outer + " caused by " + root.getClass().getSimpleName() + ": " + detail;
    }

    private static FeignException findClientFailure(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof FeignException feign && feign.status() >= 400 && feign.status() < 500) {
                return feign;
            }
        }
        return null;
    }

    /** An HTTP rejection means the dependency responded and should not trip the breaker. */
    public static final class ClientRejection implements Predicate<Throwable> {
        @Override
        public boolean test(Throwable failure) {
            return findClientFailure(failure) != null;
        }
    }
}
