package pt.urbanfix.incidents;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableScheduling;

import pt.urbanfix.shared.ApiErrors;
import pt.urbanfix.shared.IdentityAccessClient;
import pt.urbanfix.shared.InternalAccess;
import pt.urbanfix.shared.ServiceSecurity;

@SpringBootApplication
@EnableScheduling
@EnableFeignClients(clients = {IdentityAccessClient.class, ReportingClients.Assets.class,
        ReportingClients.Photos.class, ReportingClients.Teams.class})
@Import({ApiErrors.class, ServiceSecurity.class, InternalAccess.class})
public class IncidentsApplication {
    public static void main(String[] args) {
        SpringApplication.run(IncidentsApplication.class, args);
    }
}
