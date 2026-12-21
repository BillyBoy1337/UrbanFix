package pt.urbanfix.frontend;

import java.util.List;
import java.util.UUID;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;

import pt.urbanfix.shared.AccountContracts.*;
import pt.urbanfix.shared.ApiPage;

@FeignClient(name = "identity", contextId = "identityUi", fallbackFactory = FrontendFallbackFactories.Identity.class)
interface IdentityUiClient {
    @PostMapping("/api/auth/login")
    AccessToken login(@RequestBody Credentials request);

    @PostMapping("/api/auth/register")
    Profile register(@RequestBody Registration request);

    @GetMapping("/internal/identity/session")
    Profile session(@RequestHeader("Authorization") String authorization);

    @PutMapping("/api/account")
    Profile update(@RequestHeader("Authorization") String authorization, @RequestBody ProfileUpdate request);

    @PutMapping("/api/account/theme")
    void changeTheme(@RequestHeader("Authorization") String authorization, @RequestBody ThemeUpdate update);

    @PutMapping("/api/account/password")
    void changePassword(@RequestHeader("Authorization") String authorization, @RequestBody PasswordUpdate request);

    @GetMapping("/api/admin/accounts")
    ApiPage<Profile> accounts(@RequestHeader("Authorization") String authorization, @RequestParam int page,
                              @RequestParam(required = false) String query, @RequestParam(required = false) Role role,
                              @RequestParam(required = false) Boolean suspended);

    @GetMapping("/api/admin/accounts/operators")
    List<OperatorOption> operators(@RequestHeader("Authorization") String authorization);

    @PutMapping("/api/admin/accounts/{id}")
    Profile administer(@RequestHeader("Authorization") String authorization, @PathVariable UUID id,
                       @RequestBody AccountUpdate update);

    @PutMapping("/api/admin/accounts/{id}/suspension")
    Profile suspension(@RequestHeader("Authorization") String authorization, @PathVariable UUID id,
                       @RequestBody SuspensionUpdate update);

    @GetMapping("/api/teams")
    List<Team> teams(@RequestHeader("Authorization") String authorization);
}
