package pt.urbanfix.shared;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public record ApiPage<T>(List<T> items, int page, int size, long total) {
    public static void validate(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || page > 100_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid pagination.");
        }
    }

    public boolean hasNext() {
        return (long) (page + 1) * size < total;
    }
}
