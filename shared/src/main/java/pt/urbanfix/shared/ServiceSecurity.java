package pt.urbanfix.shared;

import java.util.List;
import java.util.Map;

import feign.FeignException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.config.ObjectPostProcessor;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DefaultOAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.oauth2.server.resource.introspection.OAuth2IntrospectionException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationEntryPointFailureHandler;
import org.springframework.web.server.ResponseStatusException;

@Configuration(proxyBeanMethods = false)
@Import(IdentityAccessClient.UnavailableFactory.class)
public class ServiceSecurity {
    @Bean
    SecurityFilterChain resourceSecurity(HttpSecurity http, IdentityAccessClient identity) throws Exception {
        var bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
        AuthenticationEntryPoint entryPoint = (request, response, failure) -> {
            if (failure instanceof AuthenticationServiceException) {
                response.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            } else {
                bearerEntryPoint.commence(request, response, failure);
            }
        };
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus",
                                "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/docs/assets/**",
                                "/internal/incidents/photo-batches/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/assets/owned", "/api/assets/registered-count").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/assets", "/api/assets/{id}", "/api/assets/catalog/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(config -> config.authenticationEntryPoint(entryPoint)
                        .withObjectPostProcessor(bearerFailures(entryPoint))
                        .opaqueToken(tokens -> tokens.introspector(token -> {
                    try {
                        var profile = identity.session("Bearer " + token);
                        return new DefaultOAuth2AuthenticatedPrincipal(
                                profile.id().toString(), Map.of("profile", profile),
                                List.of(new SimpleGrantedAuthority("ROLE_" + profile.role().name())));
                    } catch (FeignException.Unauthorized | FeignException.Forbidden invalid) {
                        throw new BadOpaqueTokenException("Invalid or expired UrbanFix token");
                    } catch (FeignException | ResponseStatusException unavailable) {
                        throw new OAuth2IntrospectionException("Identity service unavailable", unavailable);
                    }
                })))
                .build();
    }

    private static ObjectPostProcessor<BearerTokenAuthenticationFilter> bearerFailures(AuthenticationEntryPoint entryPoint) {
        return new ObjectPostProcessor<>() {
            @Override
            public <O extends BearerTokenAuthenticationFilter> O postProcess(O filter) {
                var failures = new AuthenticationEntryPointFailureHandler(entryPoint);
                failures.setRethrowAuthenticationServiceException(false);
                filter.setAuthenticationFailureHandler(failures);
                return filter;
            }
        };
    }
}
