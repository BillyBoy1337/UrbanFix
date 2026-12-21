package pt.urbanfix.identity;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.AccountContracts.*;
import pt.urbanfix.shared.ApiPage;

@RestController
class AccountController {
    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(30);
    private final AccountService accounts;
    private final JwtEncoder jwtEncoder;

    AccountController(AccountService accounts, JwtEncoder jwtEncoder) {
        this.accounts = accounts;
        this.jwtEncoder = jwtEncoder;
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    Profile register(@Valid @RequestBody Registration registration) {
        return accounts.register(registration);
    }

    @PostMapping("/api/auth/login")
    AccessToken login(@Valid @RequestBody Credentials credentials) {
        var account = accounts.authenticate(credentials);
        return new AccessToken(IdentitySecurity.issue(jwtEncoder, account, TOKEN_LIFETIME),
                TOKEN_LIFETIME.toSeconds(), account.profile());
    }

    @GetMapping({"/api/account", "/internal/identity/session"})
    Profile current(@AuthenticationPrincipal Jwt token) {
        return accounts.current(token);
    }

    @PutMapping("/api/account")
    Profile update(@AuthenticationPrincipal Jwt token, @Valid @RequestBody ProfileUpdate request) {
        return accounts.update(token, request);
    }

    @PutMapping("/api/account/theme")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void theme(@AuthenticationPrincipal Jwt token, @Valid @RequestBody ThemeUpdate request) {
        accounts.changeTheme(token, request);
    }

    @PutMapping("/api/account/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void password(@AuthenticationPrincipal Jwt token, @Valid @RequestBody PasswordUpdate request) {
        accounts.changePassword(token, request);
    }

    @GetMapping("/api/admin/accounts")
    ApiPage<Profile> accounts(@AuthenticationPrincipal Jwt token, @RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "25") int size,
                              @Valid @ModelAttribute AccountFilters filters) {
        return accounts.list(token, page, size, filters);
    }

    @GetMapping("/api/admin/accounts/operators")
    List<OperatorOption> operators(@AuthenticationPrincipal Jwt token) {
        return accounts.operators(token);
    }

    @PutMapping("/api/admin/accounts/{id}")
    Profile administer(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                       @Valid @RequestBody AccountUpdate request) {
        return accounts.administer(token, id, request);
    }

    @PutMapping("/api/admin/accounts/{id}/suspension")
    Profile suspension(@AuthenticationPrincipal Jwt token, @PathVariable UUID id,
                       @Valid @RequestBody SuspensionUpdate request) {
        return accounts.suspension(token, id, request);
    }

    @GetMapping("/api/teams")
    List<Team> teams(@AuthenticationPrincipal Jwt token) {
        return accounts.teams(token);
    }
}
