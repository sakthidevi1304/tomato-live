package tomato_live.config;

import java.net.URI;
import java.util.Locale;
import javax.sql.DataSource;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@Profile("test")
public class IsolatedTestDataSourceConfiguration {
    @Bean
    DataSource dataSource(Environment environment) {
        String testUrl = required(environment, "TEST_DB_URL");
        String testUsername = required(environment, "TEST_DB_USERNAME");
        String testPassword = required(environment, "TEST_DB_PASSWORD");
        requireDifferentDatabase(testUrl, environment.getProperty("DB_URL"), "DB_URL");
        requireDifferentDatabase(testUrl,
                environment.getProperty("SPRING_DATASOURCE_URL"), "SPRING_DATASOURCE_URL");

        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(testUrl);
        dataSource.setUsername(testUsername);
        dataSource.setPassword(testPassword);
        dataSource.setDriverClassName("org.postgresql.Driver");
        return dataSource;
    }

    static void requireDifferentDatabase(String testUrl, String applicationUrl,
                                         String applicationProperty) {
        if (applicationUrl != null && databaseTarget(testUrl, "TEST_DB_URL")
                .equals(databaseTarget(applicationUrl, applicationProperty))) {
            throw new IllegalStateException(
                    "TEST_DB_URL must target a different PostgreSQL database than "
                            + applicationProperty + ".");
        }
    }

    private static String required(Environment environment, String propertyName) {
        String value = environment.getProperty(propertyName);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(propertyName
                    + " must be configured to use the isolated test database.");
        }
        return value.trim();
    }

    private static String databaseTarget(String jdbcUrl, String propertyName) {
        try {
            if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:")) {
                throw new IllegalArgumentException();
            }
            URI uri = URI.create(jdbcUrl.substring("jdbc:".length()));
            if (!"postgresql".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null || uri.getPath() == null
                    || uri.getPath().length() < 2 || uri.getUserInfo() != null) {
                throw new IllegalArgumentException();
            }
            String path = uri.getPath().replaceAll("/+$", "");
            int port = uri.getPort() < 0 ? 5432 : uri.getPort();
            return uri.getHost().toLowerCase(Locale.ROOT) + ":" + port + path;
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(propertyName
                    + " must be a valid PostgreSQL JDBC URL without embedded credentials.");
        }
    }
}
