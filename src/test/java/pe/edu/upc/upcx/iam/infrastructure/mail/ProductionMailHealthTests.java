package pe.edu.upc.upcx.iam.infrastructure.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import jakarta.mail.MessagingException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.mail.autoconfigure.MailHealthContributorAutoConfiguration;
import org.springframework.boot.mail.health.MailHealthIndicator;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class ProductionMailHealthTests {
    @Test
    void productionOmitsTheUnusedSmtpHealthCheck() {
        var sender = mock(JavaMailSenderImpl.class);

        context(sender).withPropertyValues("spring.profiles.active=production").run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(JavaMailSenderImpl.class);
            assertThat(app.getEnvironment().getProperty("upcx.mail-provider")).isEqualTo("resend");
            assertThat(app).doesNotHaveBean("mailHealthContributor");
            assertThat(app).doesNotHaveBean(MailHealthIndicator.class);
            verifyNoInteractions(sender);
        });
    }

    @Test
    void onlyTheStagingImageKeepsItsMailInTheLog() {
        context(mock(JavaMailSenderImpl.class)).withPropertyValues("spring.profiles.active=production", "STAGING_MAIL_PROVIDER=log")
            .run(app -> assertThat(app.getEnvironment().getProperty("upcx.mail-provider")).isEqualTo("log"));
    }

    @Test
    void defaultConfigurationKeepsTheSmtpHealthCheck() throws MessagingException {
        assertSmtpHealthCheck("");
    }

    @Test
    void localProfileKeepsTheSmtpHealthCheck() throws MessagingException {
        assertSmtpHealthCheck("local");
    }

    private static void assertSmtpHealthCheck(String profile) throws MessagingException {
        var sender = mock(JavaMailSenderImpl.class);
        doThrow(new MessagingException("Synthetic offline SMTP")).when(sender).testConnection();
        var runner = context(sender);
        if (!profile.isEmpty()) runner = runner.withPropertyValues("spring.profiles.active=" + profile);

        runner.run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(MailHealthIndicator.class);
            assertThat(app.getEnvironment().getProperty("upcx.mail-provider")).isEqualTo("smtp");
            assertThat(app.getBean(MailHealthIndicator.class).health().getStatus()).isEqualTo(Status.DOWN);
            verify(sender).testConnection();
        });
    }

    private static ApplicationContextRunner context(JavaMailSenderImpl sender) {
        return new ApplicationContextRunner()
            .withPropertyValues("spring.config.location=classpath:application.properties")
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(MailHealthContributorAutoConfiguration.class))
            .withBean(JavaMailSenderImpl.class, () -> sender);
    }
}
