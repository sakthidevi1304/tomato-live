package tomato_live;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import org.junit.jupiter.api.Test;

class ProductionDatabaseConfigurationTests {
    @Test
    void productionProfileUsesValidationFlywayAndDisablesSqlLogging() throws IOException {
        Properties production = load("application-prod.properties");

        assertThat(production.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(production.getProperty("spring.jpa.show-sql")).isEqualTo("false");
        assertThat(production.getProperty("logging.level.org.hibernate.SQL")).isEqualTo("OFF");
        assertThat(production.getProperty("logging.level.org.hibernate.orm.jdbc.bind")).isEqualTo("OFF");
        assertThat(production.getProperty("spring.flyway.enabled")).isEqualTo("true");
        assertThat(production.getProperty("spring.flyway.baseline-on-migrate")).isEqualTo("true");
        assertThat(production.getProperty("spring.flyway.baseline-version")).isEqualTo("1");
        assertThat(production.getProperty("spring.flyway.clean-disabled")).isEqualTo("true");
    }

    @Test
    void defaultProfileRetainsLocalDevelopmentSettings() throws IOException {
        Properties local = load("application.properties");

        assertThat(local.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("update");
        assertThat(local.getProperty("spring.jpa.show-sql")).isEqualTo("true");
        assertThat(local.getProperty("spring.flyway.enabled")).isEqualTo("false");
    }

    @Test
    void baselineMigrationsDoNotDropOrDeleteExistingData() throws IOException {
        String initialSchema = loadText("db/migration/V1__baseline_schema.sql");
        String authTable = loadText("db/migration/V2__add_actor_credentials.sql");
        String migrations = initialSchema + authTable;

        assertThat(migrations).contains("CREATE TABLE customers", "CREATE TABLE orders",
                "CREATE TABLE IF NOT EXISTS actor_credentials");
        assertThat(migrations.toUpperCase()).doesNotContain("DROP TABLE", "TRUNCATE TABLE", "DELETE FROM");
    }

    private Properties load(String resource) throws IOException {
        Properties properties = new Properties();
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) throw new IOException("Missing configuration resource: " + resource);
            properties.load(stream);
        }
        return properties;
    }

    private String loadText(String resource) throws IOException {
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            if (stream == null) throw new IOException("Missing migration resource: " + resource);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
