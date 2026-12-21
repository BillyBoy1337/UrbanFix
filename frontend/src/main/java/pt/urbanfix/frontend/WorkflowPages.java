package pt.urbanfix.frontend;

import java.io.IOException;
import java.util.UUID;

import feign.FeignException;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pt.urbanfix.shared.FeignProblems;
import pt.urbanfix.shared.IncidentContracts.State;
import pt.urbanfix.shared.PhotoContracts;
import pt.urbanfix.shared.WorkflowContracts.*;

@Controller
class WorkflowPages {
    private final IncidentUiClient incidents;

    WorkflowPages(IncidentUiClient incidents) {
        this.incidents = incidents;
    }

    @PostMapping("/incidents/{id}/state")
    String change(@PathVariable UUID id, @RequestParam State nextState, @RequestParam(required = false) UUID teamId,
                  @RequestParam String reason, @RequestParam(required = false) MultipartFile resolutionPhoto,
                  @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) throws IOException {
        try {
            if (resolutionPhoto != null && resolutionPhoto.getSize() > PhotoContracts.MAX_PHOTO_BYTES) {
                redirect.addFlashAttribute("error", "The resolution photo must be 5 MB or smaller.");
                return "redirect:/incidents/" + id;
            }
            byte[] photo = resolutionPhoto == null || resolutionPhoto.isEmpty() ? null : resolutionPhoto.getBytes();
            incidents.change(user.authorization(), id, new Change(nextState, teamId, reason, photo));
            redirect.addFlashAttribute("success", "Incident status updated.");
        } catch (FeignException.BadRequest | FeignException.Conflict invalid) {
            redirect.addFlashAttribute("error", FeignProblems.detail(invalid,
                    "Check the selected action, reason, team, and photo. Validation requires an accepted report."));
        }
        return "redirect:/incidents/" + id;
    }

    @PostMapping("/incidents/{id}/reports/{report}/decision")
    String moderate(@PathVariable UUID id, @PathVariable UUID report, @Valid @ModelAttribute ReportDecision decision,
                    BindingResult errors, @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Provide a decision and reason.");
        } else {
            incidents.moderate(user.authorization(), id, report, decision);
            redirect.addFlashAttribute("success", "Report decision recorded.");
        }
        return "redirect:/incidents/" + id;
    }

    @PostMapping("/incidents/{id}/reports/{report}/abuse-flags")
    String flagAbusiveReporter(@PathVariable UUID id, @PathVariable UUID report,
                               @Valid @ModelAttribute AbuseFlagInput input, BindingResult errors,
                               @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Describe why this reporter may be abusive.");
        } else {
            incidents.flagAbusiveReporter(user.authorization(), id, report, input);
            redirect.addFlashAttribute("success", "Reporter flag sent to administrators.");
        }
        return "redirect:/incidents/" + id;
    }

    @PostMapping("/incidents/{id}/complaints")
    String complain(@PathVariable UUID id, @Valid @ModelAttribute ComplaintInput input, BindingResult errors,
                    @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Describe the complaint in up to 500 characters.");
        } else {
            incidents.complain(user.authorization(), id, input);
            redirect.addFlashAttribute("success", "Complaint sent to moderation.");
        }
        return "redirect:/incidents/" + id;
    }

    @PostMapping("/admin/incidents/{id}/visibility")
    String visibility(@PathVariable UUID id, @RequestParam boolean hidden,
                      @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        incidents.visibility(user.authorization(), id, hidden);
        redirect.addFlashAttribute("success", hidden ? "Incident hidden from public view." : "Incident visible again.");
        return "redirect:/incidents/" + id;
    }

    @GetMapping("/moderation/complaints")
    String complaints(@RequestParam(defaultValue = "OPEN") ComplaintStatus status,
                      @RequestParam(defaultValue = "0") int page, @AuthenticationPrincipal SessionUser user, Model model) {
        model.addAttribute("complaints", incidents.complaints(user.authorization(), status, page));
        model.addAttribute("status", status);
        model.addAttribute("statuses", ComplaintStatus.values());
        return "complaints";
    }

    @PostMapping("/moderation/complaints/{id}")
    String decide(@PathVariable UUID id, @Valid @ModelAttribute ComplaintDecision decision, BindingResult errors,
                  @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Provide a complaint decision and reason.");
        } else {
            incidents.decide(user.authorization(), id, decision);
            redirect.addFlashAttribute("success", "Complaint reviewed.");
        }
        return "redirect:/moderation/complaints";
    }

    @GetMapping("/notifications")
    String notifications(@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "false") boolean unread,
                         @AuthenticationPrincipal SessionUser user, Model model) {
        var token = user.authorization();
        var notifications = incidents.notifications(token, page, unread, 24);
        model.addAttribute("notifications", notifications);
        model.addAttribute("unreadOnly", unread);
        model.addAttribute("unreadCount", unread ? notifications.total() : incidents.notifications(token, 0, true, 1).total());
        return "notifications";
    }

    @PostMapping("/notifications/{id}")
    String read(@PathVariable long id, @RequestParam(defaultValue = "false") boolean unread,
                @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        incidents.read(user.authorization(), id);
        if (unread) redirect.addAttribute("unread", true);
        return "redirect:/notifications";
    }

    @PostMapping("/notifications/read-all")
    String readAll(@AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        incidents.readAll(user.authorization());
        redirect.addFlashAttribute("success", "All notifications marked as read.");
        return "redirect:/notifications";
    }

    @PostMapping("/admin/abuse-flags/{id}/review")
    String reviewAbuseFlag(@PathVariable UUID id, @AuthenticationPrincipal SessionUser user,
                           RedirectAttributes redirect) {
        incidents.reviewAbuseFlag(user.authorization(), id);
        redirect.addFlashAttribute("success", "Abuse flag marked reviewed.");
        return "redirect:/admin/abuse-flags";
    }

    @GetMapping("/admin/priority")
    String priority(@AuthenticationPrincipal SessionUser user, Model model) {
        String authorization = user.authorization();
        model.addAttribute("weights", incidents.weights(authorization));
        model.addAttribute("zoneWeights", incidents.zoneWeights(authorization));
        return "priority";
    }

    @PostMapping("/admin/priority/preview")
    String previewPriority(@Valid @ModelAttribute PriorityWeights proposed, BindingResult errors,
                           @AuthenticationPrincipal SessionUser user, Model model) {
        String authorization = user.authorization();
        model.addAttribute("zoneWeights", incidents.zoneWeights(authorization));
        if (errors.hasErrors()) {
            model.addAttribute("weights", incidents.weights(authorization));
            model.addAttribute("error", "Use whole number weights between 0 and 1000.");
        } else {
            model.addAttribute("weights", proposed);
            model.addAttribute("preview", incidents.previewPriorities(authorization, proposed));
        }
        return "priority";
    }

    @PostMapping("/admin/analytics/priority")
    String weights(@Valid @ModelAttribute PriorityWeights input, BindingResult errors,
                   @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Use weights between 0 and 1000.");
        } else {
            incidents.weights(user.authorization(), input);
            redirect.addFlashAttribute("success", "Priority weights saved.");
        }
        return "redirect:/admin/priority";
    }

    @PostMapping("/admin/analytics/zones")
    String zone(@Valid @ModelAttribute ZoneWeight input, BindingResult errors,
                @AuthenticationPrincipal SessionUser user, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Enter a zone name and a weight between 0 and 1000.");
        } else {
            incidents.zoneWeight(user.authorization(), input);
            redirect.addFlashAttribute("success", "Zone weight saved.");
        }
        return "redirect:/admin/priority";
    }
}
