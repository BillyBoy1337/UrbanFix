package pt.urbanfix.identity;

import java.util.UUID;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;

import pt.urbanfix.shared.AccountContracts.Role;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "urbanfix.demo.enabled", havingValue = "true")
class DemoAccounts {
    @Bean
    ApplicationRunner seedAccounts(JdbcClient database, PasswordEncoder passwords, Environment environment) {
        return args -> {
            var password = environment.getRequiredProperty("urbanfix.demo.password");
            if (password.length() < 12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
                throw new IllegalArgumentException("Demo password must be at least 12 characters and at most 72 UTF-8 bytes.");
            }
            var hash = passwords.encode(password);
            insert(database, 1, "admin", "Inês Matos", Role.ADMIN, null, hash);
            insert(database, 11, "citizen", "Mariana Lopes", Role.CITIZEN, null, hash);
            insert(database, 12, "citizen2", "Tiago Almeida", Role.CITIZEN, null, hash);
            insert(database, 21, "operator", "Miguel Ferreira", Role.ASSET_OPERATOR, null, hash);
            insert(database, 22, "operator2", "Sofia Nunes", Role.ASSET_OPERATOR, null, hash);
            insert(database, 31, "team", "Clara Martins", Role.TECHNICAL_TEAM, id(21), hash);
            insert(database, 32, "team2", "André Pires", Role.TECHNICAL_TEAM, id(22), hash);
            insert(database, 41, "moderator", "Beatriz Sousa", Role.MODERATOR, null, hash);
            if (environment.getProperty("urbanfix.demo.expanded", boolean.class, false)) {
                seedExpandedAccounts(database, hash);
            }
        };
    }

    private static void seedExpandedAccounts(JdbcClient database, String hash) {
        insert(database, 23, "operator3", "Teresa Carvalho", Role.ASSET_OPERATOR, null, hash);
        insert(database, 33, "team3", "Inês Rodrigues", Role.TECHNICAL_TEAM, id(21), hash);
        insert(database, 34, "team4", "Nuno Antunes", Role.TECHNICAL_TEAM, id(22), hash);
        insert(database, 35, "team5", "Leonor Marques", Role.TECHNICAL_TEAM, id(23), hash);
        insert(database, 36, "team6", "Diogo Batista", Role.TECHNICAL_TEAM, id(23), hash);
        insert(database, 42, "moderator2", "Artur Oliveira", Role.MODERATOR, null, hash);
        String[] residents = {"Marta Barros", "Nuno Silva", "Ana Rocha", "Ricardo Almeida", "Joana Correia",
                "Bruno Teixeira", "Rita Gonçalves", "Hugo Costa", "Sara Monteiro", "João Lopes",
                "Carolina Dias", "Vasco Martins", "Mafalda Santos", "Pedro Pereira", "Bárbara Azevedo",
                "Daniel Sousa", "Sofia Freitas", "Luís Cardoso", "Eva Fonseca", "David Reis"};
        for (int index = 0; index < residents.length; index++) {
            insert(database, 100 + index, "resident" + (index + 1), residents[index], Role.CITIZEN, null, hash);
        }
    }

    private static void insert(JdbcClient database, int suffix, String name, String displayName, Role role,
                               UUID operator, String hash) {
        database.sql("""
                INSERT INTO account(id, email, display_name, password_hash, role, operator_id)
                SELECT :id, :email, :name, :hash, :role, :operator
                WHERE CAST(:operator AS uuid) IS NULL OR EXISTS (
                    SELECT 1 FROM account WHERE id = :operator AND role = 'ASSET_OPERATOR'
                )
                ON CONFLICT DO NOTHING
                """)
                .param("id", id(suffix)).param("email", name + "@urbanfix.test").param("name", displayName)
                .param("hash", hash).param("role", role.name()).param("operator", operator).update();
    }

    private static UUID id(int suffix) {
        return UUID.fromString("10000000-0000-4000-8000-%012d".formatted(suffix));
    }
}
