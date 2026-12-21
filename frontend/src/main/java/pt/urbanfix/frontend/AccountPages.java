package pt.urbanfix.frontend;

import java.util.UUID;

import feign.FeignException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import pt.urbanfix.shared.AccountContracts.*;

@Controller
class AccountPages {
    private final IdentityUiClient identity;
    private final IncidentUiClient incidents;

    AccountPages(IdentityUiClient identity, IncidentUiClient incidents) {
        this.identity = identity;
        this.incidents = incidents;
    }

    @GetMapping("/login")
    String login() {
        return "login";
    }

    @GetMapping("/register")
    String registration() {
        return "register";
    }

    @PostMapping("/register")
    String register(@Valid @ModelAttribute Registration input, BindingResult errors, Model model) {
        model.addAttribute("name", input.displayName());
        model.addAttribute("email", input.email());
        if (errors.hasErrors()) {
            model.addAttribute("error", "Enter a name, a valid email, and a password of at least 12 characters.");
            return "register";
        }
        try {
            identity.register(input);
            return "redirect:/login?registered";
        } catch (FeignException.Conflict conflict) {
            model.addAttribute("error", "That email is already registered.");
        } catch (FeignException.BadRequest invalid) {
            model.addAttribute("error", "Check your email and use a password of up to 72 UTF-8 bytes.");
        }
        return "register";
    }

    @GetMapping("/profile")
    String profile(@RequestAttribute Profile viewer, @AuthenticationPrincipal SessionUser user, Model model) {
        model.addAttribute("profile", viewer);
        try {
            model.addAttribute("reputation", incidents.reputation(user.authorization()));
        } catch (FeignException | ResponseStatusException unavailable) {
            model.addAttribute("reputationUnavailable", true);
        }
        return "profile";
    }

    @PostMapping("/profile")
    String profile(@AuthenticationPrincipal SessionUser user, @Valid @ModelAttribute ProfileUpdate input,
                   BindingResult errors, HttpServletRequest request, HttpServletResponse response,
                   Authentication authentication, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Check your contact details and preference values.");
            return "redirect:/profile";
        }
        try {
            Profile updated = identity.update(user.authorization(), input);
            if (!updated.email().equals(user.email())) {
                new SecurityContextLogoutHandler().logout(request, response, authentication);
                return "redirect:/login?updated";
            }
            redirect.addFlashAttribute("success", "Profile saved.");
        } catch (FeignException.Conflict duplicate) {
            redirect.addFlashAttribute("error", "That email is already registered.");
        }
        return "redirect:/profile";
    }

    @PostMapping("/profile/theme")
    String theme(@AuthenticationPrincipal SessionUser user, @RequestParam Theme theme, RedirectAttributes redirect) {
        identity.changeTheme(user.authorization(), new ThemeUpdate(theme));
        redirect.addFlashAttribute("success", "Appearance preference saved.");
        return "redirect:/profile";
    }

    @PostMapping("/profile/password")
    String password(@AuthenticationPrincipal SessionUser user, @Valid @ModelAttribute PasswordUpdate input,
                    BindingResult errors, HttpServletRequest request, HttpServletResponse response,
                    Authentication authentication, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Use a new password of at least 12 characters.");
            return "redirect:/profile";
        }
        try {
            identity.changePassword(user.authorization(), input);
            new SecurityContextLogoutHandler().logout(request, response, authentication);
            return "redirect:/login?updated";
        } catch (FeignException.BadRequest invalid) {
            redirect.addFlashAttribute("error", "Check your current password and use up to 72 UTF-8 bytes.");
            return "redirect:/profile";
        }
    }

    @GetMapping("/admin/accounts")
    String users(@AuthenticationPrincipal SessionUser user, @RequestParam(defaultValue = "0") int page,
                 @Valid @ModelAttribute("filters") AccountFilters filters, Model model) {
        String authorization = user.authorization();
        model.addAttribute("accounts", identity.accounts(authorization, page, filters.query(), filters.role(), filters.suspended()));
        var operators = identity.operators(authorization);
        model.addAttribute("operators", operators);
        model.addAttribute("operatorNames", operators.stream().collect(java.util.stream.Collectors.toMap(
                OperatorOption::id, OperatorOption::displayName)));
        model.addAttribute("roles", Role.values());
        return "accounts";
    }

    @GetMapping("/admin/abuse-flags")
    String flags(@AuthenticationPrincipal SessionUser user, @RequestParam(defaultValue = "0") int page, Model model) {
        model.addAttribute("flags", incidents.abuseFlags(user.authorization(), page, 25));
        return "abuse-flags";
    }

    @PostMapping("/admin/accounts/{id}")
    String administer(@AuthenticationPrincipal SessionUser user, @PathVariable UUID id,
                     @Valid @ModelAttribute AccountUpdate update, BindingResult errors, RedirectAttributes redirect) {
        if (errors.hasErrors()) {
            redirect.addFlashAttribute("error", "Choose a role and, for a technical team, select its operator.");
        } else {
            try {
                identity.administer(user.authorization(), id, update);
                redirect.addFlashAttribute("success", "Account access updated.");
            } catch (FeignException.Conflict | FeignException.BadRequest | FeignException.Forbidden failure) {
                redirect.addFlashAttribute("error", "That account change is not available. Check the team and operator assignments.");
            }
        }
        return "redirect:/admin/accounts";
    }

    @PostMapping("/admin/accounts/{id}/suspension")
    String suspension(@AuthenticationPrincipal SessionUser user, @PathVariable UUID id,
                      @RequestParam boolean suspended, @RequestParam(defaultValue = "false") boolean returnToFlags,
                      RedirectAttributes redirect) {
        identity.suspension(user.authorization(), id, new SuspensionUpdate(suspended));
        redirect.addFlashAttribute("success", suspended ? "Account suspended." : "Account reactivated.");
        return returnToFlags ? "redirect:/admin/abuse-flags" : "redirect:/admin/accounts";
    }
}
