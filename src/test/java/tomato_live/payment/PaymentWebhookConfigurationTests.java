package tomato_live.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.ObjectMapper;
import tomato_live.order.OrderRepository;

class PaymentWebhookConfigurationTests {
    @Test
    void applicationContextFailsWhenWebhookSecretIsMissing() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withUserConfiguration(WebhookServiceConfiguration.class)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("Could not resolve placeholder 'app.payment.webhook.secret'");
                });
    }

    @Test
    void applicationContextFailsWhenWebhookSecretIsBlank() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
                .withUserConfiguration(WebhookServiceConfiguration.class)
                .withPropertyValues("app.payment.webhook.secret=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("PAYMENT_WEBHOOK_SECRET must be configured.");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @Import(PaymentWebhookService.class)
    static class WebhookServiceConfiguration {
        @Bean ObjectMapper objectMapper() { return mock(ObjectMapper.class); }
        @Bean PaymentWebhookRequestRepository requestRepository() {
            return mock(PaymentWebhookRequestRepository.class);
        }
        @Bean PaymentWebhookEventRepository eventRepository() {
            return mock(PaymentWebhookEventRepository.class);
        }
        @Bean OrderRepository orderRepository() { return mock(OrderRepository.class); }
    }
}
