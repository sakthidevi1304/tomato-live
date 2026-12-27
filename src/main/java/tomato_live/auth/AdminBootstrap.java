package tomato_live.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.auth.bootstrap-admin", name = "enabled", havingValue = "true")
public class AdminBootstrap implements ApplicationRunner {
    private final AuthService authService;
    private final String actorId;
    private final String password;

    public AdminBootstrap(AuthService authService,
                          @Value("${app.auth.bootstrap-admin.actor-id:}") String actorId,
                          @Value("${app.auth.bootstrap-admin.password:}") String password) {
        this.authService = authService;
        this.actorId = actorId;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        authService.bootstrapAdmin(actorId, password);
    }
}
