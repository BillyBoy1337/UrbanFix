package pt.urbanfix.assets;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;

import pt.urbanfix.shared.ApiErrors;
import pt.urbanfix.shared.IdentityAccessClient;
import pt.urbanfix.shared.ServiceSecurity;

@SpringBootApplication
@EnableFeignClients(clients = IdentityAccessClient.class)
@Import({ApiErrors.class, ServiceSecurity.class})
public class AssetsApplication {
    public static void main(String[] args) {
        SpringApplication.run(AssetsApplication.class, args);
    }
}
