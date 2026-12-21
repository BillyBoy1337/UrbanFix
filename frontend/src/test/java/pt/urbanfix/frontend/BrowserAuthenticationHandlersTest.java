package pt.urbanfix.frontend;

import java.util.List;

import feign.FeignException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.web.server.ResponseStatusException;
import pt.urbanfix.shared.AccountContracts.Credentials;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BrowserAuthenticationHandlersTest {
    @Test
    void loginFailureDistinguishesInvalidCredentialsFromUnavailableIdentity() throws Exception {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        var handler = BrowserAuthenticationHandlers.loginFailure();

        handler.onAuthenticationFailure(request, response, new BadCredentialsException("invalid"));
        assertThat(response.getHeader("Location")).isEqualTo("/login?error");

        response = new MockHttpServletResponse();
        handler.onAuthenticationFailure(request, response, new AuthenticationServiceException("offline"));
        assertThat(response.getHeader("Location")).isEqualTo("/login?unavailable");
    }

    @Test
    void identityFallbackBecomesServiceUnavailableWhileBadCredentialsStayInvalid() {
        var identity = mock(IdentityUiClient.class);
        var request = new UsernamePasswordAuthenticationToken("citizen@example.test", "password");
        var provider = new BrowserSecurity.LoginProvider(identity);
        when(identity.login(any(Credentials.class)))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> provider.authenticate(request))
                .isInstanceOf(AuthenticationServiceException.class);

        var deniedIdentity = mock(IdentityUiClient.class);
        when(deniedIdentity.login(any(Credentials.class)))
                .thenThrow(mock(FeignException.Unauthorized.class));
        assertThatThrownBy(() -> new BrowserSecurity.LoginProvider(deniedIdentity).authenticate(request))
                .isInstanceOf(BadCredentialsException.class);

        var unauthorized = mock(FeignException.Unauthorized.class);
        when(unauthorized.status()).thenReturn(401);
        IdentityUiClient fallback = new FrontendFallbackFactories.Identity().create(unauthorized);
        assertThatThrownBy(() -> fallback.login(new Credentials("citizen@example.test", "wrong")))
                .isSameAs(unauthorized);
    }

    @Test
    void savedRequestKeepsLocalPathAndQueryButNeverRedirectsToAnotherOrigin() throws Exception {
        var savedRequest = mock(SavedRequest.class);
        when(savedRequest.getRedirectUrl()).thenReturn("https://attacker.example/admin/accounts?page=2");
        assertThat(BrowserAuthenticationHandlers.safeSavedPath(savedRequest, ""))
                .isEqualTo("/admin/accounts?page=2");

        when(savedRequest.getRedirectUrl()).thenReturn("https://attacker.example//evil.example/path");
        assertThat(BrowserAuthenticationHandlers.safeSavedPath(savedRequest, "")).isNull();
    }

    @Test
    void successRedirectUsesSavedLocalPageOrRoleDefault() throws Exception {
        var requestCache = mock(RequestCache.class);
        var savedRequest = mock(SavedRequest.class);
        when(savedRequest.getRedirectUrl()).thenReturn("https://urbanfix.test/admin/accounts?page=1");
        when(requestCache.getRequest(org.mockito.ArgumentMatchers.any(HttpServletRequest.class),
                org.mockito.ArgumentMatchers.any())).thenReturn(savedRequest);
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();

        BrowserAuthenticationHandlers.roleAwareSuccess(requestCache)
                .onAuthenticationSuccess(request, response, authentication("ROLE_ADMIN"));

        assertThat(response.getHeader("Location")).isEqualTo("/admin/accounts?page=1");
        verify(requestCache).removeRequest(request, response);
    }

    @Test
    void successWithoutSavedRequestRedirectsToRoleLanding() throws Exception {
        var requestCache = mock(RequestCache.class);
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        when(requestCache.getRequest(request, response)).thenReturn(null);

        for (String role : List.of("CITIZEN", "ASSET_OPERATOR", "TECHNICAL_TEAM", "MODERATOR", "ADMIN")) {
            BrowserAuthenticationHandlers.roleAwareSuccess(requestCache)
                    .onAuthenticationSuccess(request, response, authentication("ROLE_" + role));
            assertThat(response.getHeader("Location")).isEqualTo("/overview");
        }
    }

    private static Authentication authentication(String role) {
        var authentication = mock(Authentication.class);
        doReturn(List.of(new SimpleGrantedAuthority(role))).when(authentication).getAuthorities();
        return authentication;
    }
}
