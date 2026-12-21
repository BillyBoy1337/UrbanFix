package pt.urbanfix.frontend;

import java.net.URI;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;

final class BrowserAuthenticationHandlers {
    private BrowserAuthenticationHandlers() {}

    static AuthenticationFailureHandler loginFailure() {
        return (request, response, failure) -> {
            String destination = failure instanceof AuthenticationServiceException
                    ? "/login?unavailable" : "/login?error";
            redirect(response, request.getContextPath() + destination);
        };
    }

    static AuthenticationSuccessHandler roleAwareSuccess(RequestCache requestCache) {
        return (request, response, authentication) -> {
            SavedRequest savedRequest = requestCache.getRequest(request, response);
            requestCache.removeRequest(request, response);
            String destination = safeSavedPath(savedRequest, request.getContextPath());
            if (destination == null) {
                destination = request.getContextPath() + "/overview";
            }
            redirect(response, destination);
        };
    }

    static void redirect(HttpServletResponse response, String location) {
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader("Location", location);
    }

    static String safeSavedPath(SavedRequest savedRequest, String contextPath) {
        if (savedRequest == null) return null;
        try {
            URI uri = URI.create(savedRequest.getRedirectUrl());
            String path = uri.getRawPath();
            String query = uri.getRawQuery();
            if (path == null || !path.startsWith("/") || path.startsWith("//") || path.contains("\\")
                    || uri.getRawFragment() != null || containsControl(path) || containsControl(query)) {
                return null;
            }
            if (!contextPath.isEmpty() && !path.equals(contextPath) && !path.startsWith(contextPath + "/")) {
                return null;
            }
            return path + (query == null ? "" : "?" + query);
        } catch (IllegalArgumentException invalidUrl) {
            return null;
        }
    }

    private static boolean containsControl(String value) {
        return value != null && value.chars().anyMatch(Character::isISOControl);
    }
}
