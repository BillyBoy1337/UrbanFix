package pt.urbanfix.identity;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import pt.urbanfix.shared.AccountContracts.*;
import pt.urbanfix.shared.ApiPage;

@Service
class AccountService {
    private final Accounts accounts;
    private final PasswordEncoder passwords;
    private final String dummyPassword;

    AccountService(Accounts accounts, PasswordEncoder passwords) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.dummyPassword = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    Profile register(Registration request) {
        try {
            return accounts.saveAndFlush(new Account(UUID.randomUUID(), normalizeEmail(request.email()),
                    request.displayName().strip(), encode(request.password()), Role.CITIZEN, null)).profile();
        } catch (DataIntegrityViolationException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That email address is already registered.");
        }
    }

    @Transactional(readOnly = true)
    Account authenticate(Credentials credentials) {
        var account = accounts.findByEmail(normalizeEmail(credentials.email())).orElse(null);
        var password = credentials.password();
        if (password.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(password, account == null ? dummyPassword : account.passwordHash)
                || account == null || account.suspended) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password.");
        }
        return account;
    }

    @Transactional(readOnly = true)
    Profile current(Jwt token) {
        return activeAccount(token).profile();
    }

    @Transactional
    Profile update(Jwt token, ProfileUpdate update) {
        var account = activeAccount(token);
        var email = normalizeEmail(update.email());
        if (!account.email.equals(email)) {
            account.tokenVersion++;
            account.email = email;
        }
        account.displayName = update.displayName().strip();
        account.phone = optional(update.phone());
        account.theme = update.theme();
        account.showMap = update.showMap();
        account.searchRadius = update.searchRadius();
        account.defaultZone = optional(update.defaultZone());
        try {
            accounts.flush();
        } catch (DataIntegrityViolationException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "That email address is already registered.");
        }
        return account.profile();
    }

    @Transactional
    void changeTheme(Jwt token, ThemeUpdate update) {
        activeAccount(token).theme = update.theme();
    }

    @Transactional
    void changePassword(Jwt token, PasswordUpdate update) {
        var account = activeAccount(token);
        if (update.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(update.currentPassword(), account.passwordHash)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is incorrect.");
        }
        account.passwordHash = encode(update.newPassword());
        account.tokenVersion++;
    }

    @Transactional(readOnly = true)
    ApiPage<Profile> list(Jwt token, int page, int size, AccountFilters filters) {
        requireRole(activeAccount(token), Role.ADMIN);
        ApiPage.validate(page, size);
        String query = optional(filters.query()).toLowerCase(Locale.ROOT);
        var result = accounts.search(query, filters.role(), filters.suspended(),
                PageRequest.of(page, size, Sort.by("displayName", "id")));
        return new ApiPage<>(result.map(Account::profile).getContent(), page, size, result.getTotalElements());
    }

    @Transactional(readOnly = true)
    List<OperatorOption> operators(Jwt token) {
        requireRole(activeAccount(token), Role.ADMIN);
        return accounts.findByRoleOrderByDisplayNameAscIdAsc(Role.ASSET_OPERATOR).stream()
                .map(account -> new OperatorOption(account.id, account.displayName, account.suspended)).toList();
    }

    @Transactional
    Profile administer(Jwt token, UUID targetId, AccountUpdate update) {
        var admin = activeAccount(token);
        requireRole(admin, Role.ADMIN);
        if (admin.id.equals(targetId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Another administrator must change your access.");
        }
        var account = find(targetId);
        UUID operatorId = update.operatorId();
        if (update.role() == Role.TECHNICAL_TEAM) {
            if (operatorId == null || operatorId.equals(targetId)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a separate asset operator.");
            }
            requireRole(find(operatorId), Role.ASSET_OPERATOR);
        } else if (operatorId != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only technical teams have an operator.");
        }
        if (account.role == Role.ASSET_OPERATOR && update.role() != account.role
                && accounts.existsByOperatorIdAndRole(account.id, Role.TECHNICAL_TEAM)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Reassign this operator's technical teams first.");
        }
        if (account.role != update.role() || account.suspended != update.suspended()
                || !java.util.Objects.equals(account.operatorId, operatorId)) {
            account.role = update.role();
            account.suspended = update.suspended();
            account.operatorId = operatorId;
            account.tokenVersion++;
        }
        return account.profile();
    }

    @Transactional
    Profile suspension(Jwt token, UUID targetId, SuspensionUpdate update) {
        var admin = activeAccount(token);
        requireRole(admin, Role.ADMIN);
        if (admin.id.equals(targetId) && update.suspended()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Another administrator must suspend your account.");
        }
        var account = find(targetId);
        if (account.suspended != update.suspended()) {
            account.suspended = update.suspended();
            account.tokenVersion++;
        }
        return account.profile();
    }

    @Transactional(readOnly = true)
    List<Team> teams(Jwt token) {
        var operator = activeAccount(token);
        requireRole(operator, Role.ASSET_OPERATOR);
        return accounts.findByOperatorIdAndRoleAndSuspendedFalseOrderByDisplayNameAsc(operator.id, Role.TECHNICAL_TEAM)
                .stream().map(account -> new Team(account.id, account.displayName)).toList();
    }

    private Account activeAccount(Jwt token) {
        var account = accounts.findById(UUID.fromString(token.getSubject())).orElse(null);
        Object version = token.getClaims().get("ver");
        if (account == null || account.suspended || !(version instanceof Number number)
                || number.longValue() != account.tokenVersion) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sign in again to continue.");
        }
        return account;
    }

    private Account find(UUID id) {
        return accounts.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found."));
    }

    private static void requireRole(Account account, Role role) {
        if (account.role != role) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have access to this action.");
        }
    }

    private String encode(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a password of up to 72 UTF-8 bytes.");
        }
        return passwords.encode(password);
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String optional(String value) {
        return value == null ? "" : value.strip();
    }
}
