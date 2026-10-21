package pe.edu.upc.upcx.iam.infrastructure.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.i18n.LocaleContextHolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

class OtpMailerTests {
    private static final String ENDPOINT = "https://api.resend.com/emails";
    private static final String SENDER = "UPC-X <acceso@example.test>";
    private static final String RECIPIENT = "synthetic@upc.edu.pe";

    @Test
    void resendSendsTheOtpWithSenderAndChallengeIdempotencyKey() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        var id = UUID.randomUUID();
        server.expect(requestTo(ENDPOINT))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Bearer synthetic-api-key"))
            .andExpect(header("Idempotency-Key", "upcx-otp/" + id))
            .andExpect(content().contentType(MediaType.APPLICATION_JSON))
            .andExpect(content().json("""
                {"from":"UPC-X <acceso@example.test>","to":["synthetic@upc.edu.pe"],
                 "subject":"UPC-X · Verify your email",
                 "text":"Your UPC-X code is: 123456\nIt expires in 10 minutes. Do not share it.\nIf you did not request it, ignore this email: without this code nobody can use your account."}
                """))
            .andRespond(withSuccess("{\"id\":\"provider-id\"}", MediaType.APPLICATION_JSON));

        new ResendOtpMailer(builder.build(), "synthetic-api-key", SENDER, ENDPOINT)
            .send(id, RECIPIENT, "verify", "123456");

        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {302, 401, 429, 500})
    void resendFailuresReturnControlled503WithoutProviderDetails(int status) {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(ENDPOINT)).andRespond(withStatus(HttpStatus.valueOf(status))
            .body("Provider failure containing synthetic-api-key and code 123456"));
        var mailer = new ResendOtpMailer(builder.build(), "synthetic-api-key", SENDER, ENDPOINT);

        assertUnavailable(() -> mailer.send(UUID.randomUUID(), RECIPIENT, "reset", "123456"));
        server.verify();
    }

    @Test
    void resendNetworkFailureReturnsControlled503() {
        var builder = RestClient.builder();
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo(ENDPOINT)).andRespond(request -> {
            throw new IOException("Synthetic connection failure");
        });
        var mailer = new ResendOtpMailer(builder.build(), "synthetic-api-key", SENDER, ENDPOINT);

        assertUnavailable(() -> mailer.send(UUID.randomUUID(), RECIPIENT, "verify", "123456"));
        server.verify();
    }

    @Test
    void smtpUsesConfiguredSenderAndTheRecoveryMessage() {
        var sender = mock(JavaMailSender.class);
        var mailer = new SmtpOtpMailer(sender, SENDER);
        mailer.send(UUID.randomUUID(), RECIPIENT, "reset", "654321");

        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(sent.capture());
        assertThat(sent.getValue().getFrom()).isEqualTo(SENDER);
        assertThat(sent.getValue().getTo()).containsExactly(RECIPIENT);
        assertThat(sent.getValue().getSubject()).isEqualTo("UPC-X · Recover your access");
        assertThat(sent.getValue().getText()).contains("654321", "10 minutes");
    }

    @Test
    void smtpFailureReturnsControlled503WithoutServerDetails() {
        var sender = mock(JavaMailSender.class);
        doThrow(new MailSendException("Secret provider diagnostics 123456"))
            .when(sender).send(any(SimpleMailMessage.class));
        assertUnavailable(() -> new SmtpOtpMailer(sender, SENDER)
            .send(UUID.randomUUID(), RECIPIENT, "verify", "123456"));
    }

    @Test
    void localDefaultsToSmtpAndProductionCanSelectResend() {
        var context = new ApplicationContextRunner()
            .withUserConfiguration(SmtpOtpMailer.class, ResendOtpMailer.class)
            .withBean(JavaMailSender.class, () -> mock(JavaMailSender.class))
            .withPropertyValues("upcx.mail-from=" + SENDER);
        context.run(app -> assertThat(app).hasSingleBean(SmtpOtpMailer.class));
        context.withPropertyValues("upcx.mail-provider=resend", "upcx.resend-api-key=synthetic-api-key")
            .run(app -> {
                assertThat(app).hasSingleBean(ResendOtpMailer.class);
                assertThat(app).doesNotHaveBean(SmtpOtpMailer.class);
            });
    }

    @Test
    void resendRejectsMissingApiKeyAndInsecureRemoteEndpoints() {
        assertThatThrownBy(() -> new ResendOtpMailer(RestClient.create(), "", SENDER, ENDPOINT))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("RESEND_API_KEY");
        assertThatThrownBy(() -> new ResendOtpMailer(RestClient.create(), "synthetic-key", SENDER,
            "http://remote.example.test/emails"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
    }

    @Test
    void spanishRequestsKeepTheSpanishCodeEmail() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("es-419"));
        try {
            var sender = mock(JavaMailSender.class);
            new SmtpOtpMailer(sender, SENDER).send(UUID.randomUUID(), RECIPIENT, "login", "111111");
            var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(sender).send(sent.capture());
            assertThat(sent.getValue().getSubject()).isEqualTo("UPC-X · Tu código de acceso");
            assertThat(sent.getValue().getText()).contains("111111", "10 minutos");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    private static void assertUnavailable(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class, error -> {
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(error.getReason()).isEqualTo("mail.unavailable");
            assertThat(error.getCause()).isNull();
        });
    }
}
