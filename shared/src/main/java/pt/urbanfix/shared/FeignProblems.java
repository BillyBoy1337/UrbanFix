package pt.urbanfix.shared;

import java.util.regex.Pattern;

import feign.FeignException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** Reads the user-facing detail that UrbanFix services return in a problem response. */
public final class FeignProblems {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pattern PLAIN_TEXT = Pattern.compile("[^\\p{Cntrl}<>]{1,300}");

    private FeignProblems() {}

    public static String detail(FeignException failure, String fallback) {
        try {
            var body = failure.contentUTF8();
            if (body == null || body.isBlank()) return fallback;
            var detail = JSON.readTree(body).path("detail");
            return detail.isString() && PLAIN_TEXT.matcher(detail.stringValue()).matches()
                    ? detail.stringValue() : fallback;
        } catch (JacksonException notAProblem) {
            return fallback;
        }
    }
}
