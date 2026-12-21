package pt.urbanfix.identity;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "urbanfix.demo.enabled=true", "urbanfix.demo.password=Fixture-password-21"})
class AccountIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    private final ObjectMapper json = new ObjectMapper();

    @Value("${local.server.port}")
    private int port;

    @Autowired private JdbcClient database;
    @Autowired private PasswordEncoder passwords;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Test
    void publicSignupCreatesCitizenAndSuspensionRevokesExistingJwt() throws Exception {
        var email = UUID.randomUUID() + "@urbanfix.test";
        var signup = request("POST", "/api/auth/register", null, """
                {"displayName":"Anabela Reis","email":"%s","password":"Spring-Citizen-21","role":"ADMIN"}
                """.formatted(email));
        assertThat(signup.statusCode()).isEqualTo(201);
        var registered = json.readTree(signup.body());
        assertThat(registered.get("role").asText()).isEqualTo("CITIZEN");
        var citizen = token(email, "Spring-Citizen-21");
        var admin = token("admin@urbanfix.test", "Fixture-password-21");

        assertThat(request("GET", "/api/admin/accounts", citizen, null).statusCode()).isEqualTo(403);
        assertThat(request("GET", "/api/admin/accounts/operators", citizen, null).statusCode()).isEqualTo(403);
        var matches = request("GET", "/api/admin/accounts?query=de%20ferreira&role=ASSET_OPERATOR&suspended=false",
                admin, null);
        assertThat(matches.statusCode()).isEqualTo(200);
        var filtered = json.readTree(matches.body());
        assertThat(filtered.get("total").asLong()).isZero();
        var operatorMatches = request("GET", "/api/admin/accounts?query=ferreira&role=ASSET_OPERATOR&suspended=false",
                admin, null);
        assertThat(operatorMatches.statusCode()).isEqualTo(200);
        assertThat(json.readTree(operatorMatches.body()).get("total").asLong()).isEqualTo(1);
        assertThat(request("GET", "/api/admin/accounts/operators", admin, null).statusCode()).isEqualTo(200);
        assertThat(request("GET", "/api/account", citizen, null).statusCode()).isEqualTo(200);
        var denied = request("PUT", "/api/admin/accounts/" + registered.get("id").asText() + "/suspension", citizen,
                """
                {"suspended":true}
                """);
        assertThat(denied.statusCode()).isEqualTo(403);
        var status = request("PUT", "/api/admin/accounts/" + registered.get("id").asText() + "/suspension", admin,
                """
                {"suspended":true}
                """);
        assertThat(status.statusCode()).isEqualTo(200);
        var suspended = request("PUT", "/api/admin/accounts/" + registered.get("id").asText() + "/suspension", admin,
                """
                {"suspended":true}
                """);
        assertThat(suspended.statusCode()).isEqualTo(200);
        assertThat(json.readTree(suspended.body()).get("role").asText()).isEqualTo("CITIZEN");
        assertThat(request("GET", "/internal/identity/session", citizen, null).statusCode()).isEqualTo(401);
        assertThat(request("GET", "/api/account", citizen, null).statusCode()).isEqualTo(401);
    }

    @Test
    void savesPreferencesAndRevokesTokensAfterPasswordChange() throws Exception {
        var email = "profile-" + UUID.randomUUID() + "@urbanfix.test";
        assertThat(request("POST", "/api/auth/register", null, """
                {"displayName":"Ana Ramos","email":"%s","password":"Spring-Profile-21"}
                """.formatted(email)).statusCode()).isEqualTo(201);
        var token = token(email, "Spring-Profile-21");
        var updated = request("PUT", "/api/account", token, """
                {"displayName":"Ana Ramos Costa","email":"%s","phone":"+351 000 000 000","theme":"DARK",
                 "showMap":false,"searchRadius":1800,"defaultZone":"Centro"}
                """.formatted(email));
        assertThat(updated.statusCode()).isEqualTo(200);
        var preferences = json.readTree(request("GET", "/api/account", token, null).body());
        assertThat(preferences.get("theme").asText()).isEqualTo("DARK");
        assertThat(preferences.get("showMap").asBoolean()).isFalse();
        assertThat(preferences.get("searchRadius").asInt()).isEqualTo(1800);
        assertThat(request("PUT", "/api/account/theme", token, """
                {"theme":"LIGHT"}
                """).statusCode()).isEqualTo(204);
        var afterTheme = json.readTree(request("GET", "/api/account", token, null).body());
        assertThat(afterTheme.get("theme").asText()).isEqualTo("LIGHT");
        assertThat(afterTheme.get("searchRadius").asInt()).isEqualTo(1800);
        assertThat(afterTheme.get("showMap").asBoolean()).isFalse();
        assertThat(request("PUT", "/api/account/password", token, """
                {"currentPassword":"Spring-Profile-21","newPassword":"Replacement-Password-21"}
                """).statusCode()).isEqualTo(204);
        assertThat(request("GET", "/api/account", token, null).statusCode()).isEqualTo(401);
        assertThat(token(email, "Replacement-Password-21")).isNotBlank();
    }

    @Test
    @Transactional
    void expandedDemoPreservesExistingAccountsAndSeedsOwnedTeams() throws Exception {
        var environment = new MockEnvironment().withProperty("urbanfix.demo.expanded", "true")
                .withProperty("urbanfix.demo.password", "Another-fixture-password-21");
        String originalHash = database.sql("SELECT password_hash FROM account WHERE email='citizen@urbanfix.test'")
                .query(String.class).single();
        var runner = new DemoAccounts().seedAccounts(database, passwords, environment);
        runner.run(null);
        runner.run(null);

        assertThat(database.sql("SELECT password_hash FROM account WHERE email='citizen@urbanfix.test'")
                .query(String.class).single()).isEqualTo(originalHash);
        assertThat(database.sql("SELECT count(*) FROM account WHERE email LIKE 'resident%@urbanfix.test'")
                .query(Long.class).single()).isEqualTo(20);
        assertThat(database.sql("""
                SELECT count(*) FROM account team JOIN account owner ON team.operator_id=owner.id
                WHERE team.role='TECHNICAL_TEAM' AND owner.role='ASSET_OPERATOR'
                """).query(Long.class).single()).isEqualTo(6);
    }

    private String token(String email, String password) throws Exception {
        var login = request("POST", "/api/auth/login", null,
                """
                {"email":"%s","password":"%s"}
                """.formatted(email, password));
        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        return json.readTree(login.body()).get("accessToken").asText();
    }

    private HttpResponse<String> request(String method, String path, String token, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        }
    }
}
