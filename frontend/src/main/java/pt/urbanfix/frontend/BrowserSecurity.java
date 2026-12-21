package pt.urbanfix.frontend;

import java.io.IOException;
import java.util.List;

import feign.FeignException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.RequestCache;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.multipart.support.MultipartFilter;

import pt.urbanfix.shared.AccountContracts.Credentials;

@Configuration(proxyBeanMethods = false)
class BrowserSecurity {
    @Bean
    FilterRegistrationBean<MultipartFilter> multipartForms() {
        var filter = new FilterRegistrationBean<>(new MultipartFilter());
        filter.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        filter.addUrlPatterns("/chargers/*", "/incidents/*");
        return filter;
    }

    @Bean
    RequestCache browserRequestCache() {
        return new HttpSessionRequestCache();
    }

    @Bean
    SecurityFilterChain browser(HttpSecurity http, IdentityUiClient identity, RequestCache browserRequestCache) throws Exception {
        return http.authenticationProvider(new LoginProvider(identity))
                .requestCache(cache -> cache.requestCache(browserRequestCache))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers("/", "/chargers", "/chargers/*", "/login", "/register", "/error",
                                "/webjars/**", "/css/**", "/js/**", "/actuator/health/**",
                                "/actuator/info", "/actuator/prometheus").permitAll()
                        .requestMatchers("/chargers/*/report").hasRole("CITIZEN")
                        .requestMatchers("/operator/**").hasRole("ASSET_OPERATOR")
                        .requestMatchers("/moderation/**").hasAnyRole("MODERATOR", "ADMIN")
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .formLogin(login -> login.loginPage("/login")
                        .successHandler(BrowserAuthenticationHandlers.roleAwareSuccess(browserRequestCache))
                        .failureHandler(BrowserAuthenticationHandlers.loginFailure())
                        .permitAll())
                .logout(logout -> logout.logoutSuccessHandler((request, response, authentication) ->
                        BrowserAuthenticationHandlers.redirect(response, request.getContextPath() + "/")))
                .addFilterBefore(new SessionGuard(identity), AuthorizationFilter.class)
                .build();
    }

    static record LoginProvider(IdentityUiClient identity) implements AuthenticationProvider {
        @Override
        public Authentication authenticate(Authentication authentication) {
            try {
                var token = identity.login(new Credentials(authentication.getName(), authentication.getCredentials().toString()));
                var profile = token.profile();
                var principal = new SessionUser(profile.id(), profile.email(), token.accessToken());
                return UsernamePasswordAuthenticationToken.authenticated(principal, null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + profile.role().name())));
            } catch (FeignException.Unauthorized | FeignException.BadRequest denied) {
                throw new BadCredentialsException("Email or password is incorrect.");
            } catch (FeignException unavailable) {
                throw new AuthenticationServiceException("Sign-in is temporarily unavailable.", unavailable);
            } catch (org.springframework.web.server.ResponseStatusException unavailable) {
                if (unavailable.getStatusCode().is5xxServerError()) {
                    throw new AuthenticationServiceException("Sign-in is temporarily unavailable.", unavailable);
                }
                throw unavailable;
            }
        }

        @Override
        public boolean supports(Class<?> type) {
            return UsernamePasswordAuthenticationToken.class.isAssignableFrom(type);
        }
    }

    private static final class SessionGuard extends OncePerRequestFilter {
        private final IdentityUiClient identity;

        private SessionGuard(IdentityUiClient identity) {
            this.identity = identity;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            String path = request.getServletPath();
            return path.startsWith("/webjars/") || path.startsWith("/css/") || path.startsWith("/js/")
                    || path.startsWith("/actuator/");
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof SessionUser user) {
                try {
                    request.setAttribute("viewer", identity.session(user.authorization()));
                } catch (FeignException.Unauthorized | FeignException.Forbidden expired) {
                    new SecurityContextLogoutHandler().logout(request, response, authentication);
                    BrowserAuthenticationHandlers.redirect(response, request.getContextPath() + "/login?expired");
                    return;
                } catch (FeignException unavailable) {
                    response.sendError(503, "Account verification is temporarily unavailable.");
                    return;
                } catch (org.springframework.web.server.ResponseStatusException unavailable) {
                    if (unavailable.getStatusCode().is5xxServerError()) {
                        response.sendError(503, "Account verification is temporarily unavailable.");
                        return;
                    }
                    throw unavailable;
                }
            }
            chain.doFilter(request, response);
        }
    }
}
