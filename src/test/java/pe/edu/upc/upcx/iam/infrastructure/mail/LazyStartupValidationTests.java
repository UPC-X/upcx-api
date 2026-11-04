package pe.edu.upc.upcx.iam.infrastructure.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import pe.edu.upc.upcx.media.infrastructure.storage.R2MediaStorage;

/** Render starts lazily to save CPU; a wrong configuration must still fail the deploy, not the first student. */
class LazyStartupValidationTests {
    private final ApplicationContextRunner lazy = new ApplicationContextRunner()
        .withInitializer(context -> context.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor()));

    @Test void theLogMailerRefusesToStartOutsideStaging() {
        lazy.withUserConfiguration(LogOtpMailer.class)
            .withPropertyValues("upcx.mail-provider=log", "upcx.web-origin=https://app.example.test")
            .run(context -> assertThat(context).hasFailed());
        lazy.withUserConfiguration(LogOtpMailer.class)
            .withPropertyValues("upcx.mail-provider=log", "upcx.web-origin=https://staging.example.test")
            .run(context -> assertThat(context).hasNotFailed());
    }

    @Test void aMissingResendKeyStopsTheStartup() {
        lazy.withUserConfiguration(HttpMailConfiguration.class)
            .withPropertyValues("upcx.mail-provider=resend", "upcx.mail-from=UPC-X <noreply@example.test>")
            .run(context -> assertThat(context).hasFailed());
    }

    @Test void publicMediaWithoutPurgeCredentialsStopsTheStartup() {
        var storage = lazy.withUserConfiguration(R2MediaStorage.class).withPropertyValues(
            "upcx.media-storage=r2", "upcx.r2.endpoint=https://storage.example.test", "upcx.r2.bucket=synthetic-private",
            "upcx.r2.access-key-id=synthetic", "upcx.r2.secret-access-key=synthetic",
            "upcx.r2.public-bucket=synthetic-public", "upcx.media-base=https://media.example.test");
        storage.run(context -> assertThat(context).hasFailed());
        storage.withPropertyValues("upcx.cloudflare.zone-id=" + "a".repeat(32), "upcx.cloudflare.purge-token=synthetic")
            .run(context -> assertThat(context).hasNotFailed());
    }
}
