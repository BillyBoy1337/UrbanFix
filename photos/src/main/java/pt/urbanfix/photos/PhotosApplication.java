package pt.urbanfix.photos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

import pt.urbanfix.shared.ApiErrors;
import pt.urbanfix.shared.InternalAccess;

@SpringBootApplication
@EnableScheduling
@EnableFeignClients(clients = PhotoReconciliation.References.class)
@Import({InternalAccess.class, ApiErrors.class})
public class PhotosApplication {
    public static void main(String[] args) {
        SpringApplication.run(PhotosApplication.class, args);
    }

    @Bean
    SecurityFilterChain photoSecurity(HttpSecurity http) throws Exception {
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(config -> config
                        .requestMatchers("/actuator/health/**", "/actuator/info", "/actuator/prometheus",
                                "/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/internal/photos/**").permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
