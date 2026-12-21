package pt.urbanfix.frontend;

import feign.FeignException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;
import pt.urbanfix.shared.FeignProblems;

@ControllerAdvice(annotations = Controller.class)
class PageErrors {
    @ExceptionHandler(ResponseStatusException.class)
    String serviceStatus(ResponseStatusException failure, HttpServletResponse response, Model model) {
        return problem(failure.getStatusCode().value(), null, response, model);
    }

    @ExceptionHandler(FeignException.class)
    String dependencyFailure(FeignException failure, HttpServletResponse response, Model model) {
        int status = failure.status();
        String conflict = status == 409 ? FeignProblems.detail(failure, null) : null;
        return problem(status >= 400 && status < 500 ? status : 503, conflict, response, model);
    }

    private String problem(int status, String conflict, HttpServletResponse response, Model model) {
        response.setStatus(status);
        model.addAttribute("message", switch (status) {
            case 400 -> "Check the values and try again.";
            case 401, 403 -> "You do not have access to this action.";
            case 405 -> "This action is unavailable in the current environment.";
            case 404 -> "This item could not be found.";
            case 409 -> conflict != null ? conflict
                    : "This item has changed or the action no longer applies. Refresh the page to see its current status.";
            case 413 -> "The upload is too large. Attach up to three photos of 5 MB each.";
            default -> "The service is temporarily unavailable. Try again shortly.";
        });
        return "problem";
    }
}
