package pt.urbanfix.assets;

import javax.sql.DataSource;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "urbanfix.demo.enabled", havingValue = "true")
class DemoInventory {
    @Bean
    ApplicationRunner seedChargers(DataSource dataSource, Environment environment) {
        var seed = new ResourceDatabasePopulator(new ClassPathResource("demo/chargers.sql"));
        seed.setSqlScriptEncoding("UTF-8");
        if (environment.getProperty("urbanfix.demo.expanded", boolean.class, false)) {
            seed.addScript(new ClassPathResource("demo/expanded-chargers.sql"));
        }
        return args -> seed.execute(dataSource);
    }
}
