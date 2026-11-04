package pe.edu.upc.upcx.iam.infrastructure.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.i18n.LocaleContextHolder;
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
    private static final String RESEND = "https://api.resend.com/emails";
    private static final String BREVO = "https://api.brevo.com/v3/smtp/email";
    private static final String MAILJET = "https://api.mailjet.com/v3.1/send";
    private static final String SENDER = "UPC-X <acceso@example.test>";
    private static final String RECIPIENT = "synthetic@upc.edu.pe";
    private static final String DAILY_QUOTA = "{\"name\":\"daily_quota_exceeded\",\"message\":\"synthetic-api-key 123456\"}";
    private static final String MONTHLY_QUOTA = "{\"name\":\"monthly_quota_exceeded\",\"message\":\"synthetic-api-key 123456\"}";
    private static final String MAILJET_ACCEPTED = "{\"Messages\":[{\"Status\":\"success\"}]}";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

    private HttpMailApi resend() { return new ResendMailApi(builder.build(), "synthetic-api-key", SENDER, RESEND); }
    private HttpMailApi brevo() { return new BrevoMailApi(builder.build(), "synthetic-brevo-key", SENDER, BREVO); }
    private HttpMailApi mailjet() { return new MailjetMailApi(builder.build(), "synthetic-mailjet-key", "synthetic-mailjet-secret", SENDER, MAILJET); }
    private static OtpMailer mailer(HttpMailApi... providers) { return new FailoverOtpMailer(List.of(providers)); }
    private static void send(OtpMailer mailer) { mailer.send(UUID.randomUUID(), RECIPIENT, "verify", "123456"); }

    @Test
    void resendSendsTheOtpWithSenderAndChallengeIdempotencyKey() {
        var id = UUID.randomUUID();
        server.expect(requestTo(RESEND))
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

        mailer(resend()).send(id, RECIPIENT, "verify", "123456");

        server.verify();
    }

    @Test
    void brevoReceivesTheSenderSplitIntoNameAndAddress() {
        server.expect(requestTo(BREVO))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("api-key", "synthetic-brevo-key"))
            .andExpect(content().json("""
                {"sender":{"name":"UPC-X","email":"acceso@example.test"},"to":[{"email":"synthetic@upc.edu.pe"}],
                 "subject":"UPC-X · Verify your email"}
                """))
            .andExpect(jsonPath("$.textContent", containsString("123456")))
            .andRespond(withStatus(HttpStatus.CREATED).body("{\"messageId\":\"provider-id\"}"));

        send(mailer(brevo()));

        server.verify();
    }

    @Test
    void mailjetAuthenticatesWithBothKeysAndConfirmsTheMessageStatus() {
        var credentials = Base64.getEncoder().encodeToString("synthetic-mailjet-key:synthetic-mailjet-secret".getBytes(StandardCharsets.UTF_8));
        server.expect(requestTo(MAILJET))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("Authorization", "Basic " + credentials))
            .andExpect(content().json("""
                {"Messages":[{"From":{"Name":"UPC-X","Email":"acceso@example.test"},"To":[{"Email":"synthetic@upc.edu.pe"}],
                 "Subject":"UPC-X · Verify your email"}]}
                """))
            .andExpect(jsonPath("$.Messages[0].TextPart", containsString("123456")))
            .andRespond(withSuccess(MAILJET_ACCEPTED, MediaType.APPLICATION_JSON));

        send(mailer(mailjet()));

        server.verify();
    }

    @Test
    void mailjetAnswering200WithoutAcceptingTheMessageIsNotASend() {
        server.expect(requestTo(MAILJET)).andRespond(withSuccess("{\"Messages\":[{\"Status\":\"error\",\"Errors\":[]}]}", MediaType.APPLICATION_JSON));

        assertRefused(() -> send(mailer(mailjet())), "mail.unavailable");
        server.verify();
    }

    @Test
    void aSpentQuotaHandsTheCodeToTheNextProvider() {
        server.expect(requestTo(RESEND)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(DAILY_QUOTA));
        server.expect(requestTo(BREVO)).andRespond(withStatus(HttpStatus.PAYMENT_REQUIRED));
        server.expect(requestTo(MAILJET)).andRespond(withSuccess(MAILJET_ACCEPTED, MediaType.APPLICATION_JSON));

        assertThatCode(() -> send(mailer(resend(), brevo(), mailjet()))).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void aProviderThatIsDownAlsoHandsTheCodeToTheNextOne() {
        server.expect(requestTo(RESEND)).andRespond(request -> { throw new IOException("Synthetic connection failure"); });
        server.expect(requestTo(BREVO)).andRespond(withStatus(HttpStatus.CREATED));

        assertThatCode(() -> send(mailer(resend(), brevo()))).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void theNextProviderIsNotUsedAfterASuccessfulSend() {
        server.expect(requestTo(RESEND)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        send(mailer(resend(), brevo(), mailjet()));

        server.verify();
    }

    @Test
    void aSpentDailyQuotaTellsWhenToComeBack() {
        server.expect(requestTo(RESEND)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(DAILY_QUOTA));

        assertRefused(() -> send(mailer(resend())), "mail.daily_quota");
        server.verify();
    }

    @Test
    void aSpentMonthlyQuotaDoesNotPromiseAnHour() {
        server.expect(requestTo(RESEND)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(MONTHLY_QUOTA));

        assertRefused(() -> send(mailer(resend())), "mail.monthly_quota");
        server.verify();
    }

    @Test
    void theDailyHourStillHoldsWhenTheFallbacksAreAlsoSpent() {
        server.expect(requestTo(RESEND)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(DAILY_QUOTA));
        server.expect(requestTo(BREVO)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo(MAILJET)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertRefused(() -> send(mailer(resend(), brevo(), mailjet())), "mail.daily_quota");
        server.verify();
    }

    @Test
    void aFallbackThatIsDownMayRecoverBeforeTheQuotaResets() {
        server.expect(requestTo(RESEND)).andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).body(DAILY_QUOTA));
        server.expect(requestTo(BREVO)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertRefused(() -> send(mailer(resend(), brevo())), "mail.unavailable");
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {302, 401, 429, 500})
    void otherProviderFailuresReturnControlled503WithoutProviderDetails(int status) {
        server.expect(requestTo(RESEND)).andRespond(withStatus(HttpStatus.valueOf(status))
            .body("Provider failure containing synthetic-api-key and code 123456"));

        assertRefused(() -> send(mailer(resend())), "mail.unavailable");
        server.verify();
    }

    @Test
    void networkFailureReturnsControlled503() {
        server.expect(requestTo(RESEND)).andRespond(request -> { throw new IOException("Synthetic connection failure"); });

        assertRefused(() -> send(mailer(resend())), "mail.unavailable");
        server.verify();
    }

    @Test
    void aMailDoesNotPrintTheCodeNorTheRecipient() {
        assertThat(new HttpMailApi.Mail("upcx-otp/synthetic", RECIPIENT, "subject", "Your code is 123456").toString())
            .doesNotContain("123456", RECIPIENT);
    }

    @Test
    void aSenderWithoutDisplayNameSendsOnlyItsAddress() {
        assertThat(HttpMailSupport.Sender.of("acceso@example.test").as("name", "email"))
            .containsOnlyKeys("email").containsEntry("email", "acceso@example.test");
        assertThat(HttpMailSupport.Sender.of(SENDER).as("Name", "Email"))
            .containsEntry("Name", "UPC-X").containsEntry("Email", "acceso@example.test");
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
        assertRefused(() -> new SmtpOtpMailer(sender, SENDER)
            .send(UUID.randomUUID(), RECIPIENT, "verify", "123456"), "mail.unavailable");
    }

    @Test
    void localDefaultsToSmtpAndProductionCanSelectResend() {
        var context = context();
        context.run(app -> assertThat(app).hasSingleBean(SmtpOtpMailer.class));
        context.withPropertyValues("upcx.mail-provider=resend", "upcx.resend-api-key=synthetic-api-key")
            .run(app -> {
                assertThat(app).hasSingleBean(FailoverOtpMailer.class);
                assertThat(app).doesNotHaveBean(SmtpOtpMailer.class);
                assertThat(app.getBean(FailoverOtpMailer.class).providers()).containsExactly("Resend");
            });
    }

    @Test
    void fallbacksJoinOnlyOnceTheirKeysAreConfigured() {
        var resend = context().withPropertyValues("upcx.mail-provider=resend", "upcx.resend-api-key=synthetic-api-key");
        resend.withPropertyValues("upcx.brevo-api-key=", "upcx.mailjet-api-key=", "upcx.mailjet-secret-key=")
            .run(app -> assertThat(app.getBean(FailoverOtpMailer.class).providers()).containsExactly("Resend"));
        resend.withPropertyValues("upcx.brevo-api-key=synthetic-brevo-key")
            .run(app -> assertThat(app.getBean(FailoverOtpMailer.class).providers()).containsExactly("Resend", "Brevo"));
        resend.withPropertyValues("upcx.brevo-api-key=synthetic-brevo-key",
                "upcx.mailjet-api-key=synthetic-mailjet-key", "upcx.mailjet-secret-key=synthetic-mailjet-secret")
            .run(app -> assertThat(app.getBean(FailoverOtpMailer.class).providers()).containsExactly("Resend", "Brevo", "Mailjet"));
    }

    @Test
    void aHalfConfiguredProviderStopsTheStartInsteadOfFailingOnTheFirstCode() {
        var context = context().withPropertyValues("upcx.mail-provider=resend");
        context.run(app -> assertThat(app).hasFailed().getFailure().rootCause().hasMessageContaining("RESEND_API_KEY"));
        context.withPropertyValues("upcx.resend-api-key=synthetic-api-key", "upcx.mailjet-api-key=synthetic-mailjet-key")
            .run(app -> assertThat(app).hasFailed().getFailure().rootCause().hasMessageContaining("MAILJET_SECRET_KEY"));
    }

    @Test
    void theLogMailerOnlyStartsOnStaging() {
        var log = context().withPropertyValues("upcx.mail-provider=log");
        log.withPropertyValues("upcx.web-origin=https://upcx-staging.onrender.com").run(app -> {
            assertThat(app).hasSingleBean(LogOtpMailer.class);
            assertThat(app).doesNotHaveBean(SmtpOtpMailer.class);
            assertThat(app).doesNotHaveBean(FailoverOtpMailer.class);
        });
        log.withPropertyValues("upcx.web-origin=https://app.upcx.tech")
            .run(app -> assertThat(app).hasFailed().getFailure().rootCause().hasMessageContaining("only runs on staging"));
    }

    @Test
    void providersRejectInsecureRemoteEndpoints() {
        assertThatThrownBy(() -> new ResendMailApi(RestClient.create(), "synthetic-key", SENDER, "http://remote.example.test/emails"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
        assertThatThrownBy(() -> new BrevoMailApi(RestClient.create(), "synthetic-key", SENDER, "http://remote.example.test/send"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
        assertThatThrownBy(() -> new MailjetMailApi(RestClient.create(), "synthetic-key", "synthetic-secret", SENDER, "http://remote.example.test/send"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("HTTPS");
    }

    @Test
    void spanishRequestsKeepTheSpanishCodeEmail() {
        LocaleContextHolder.setLocale(Locale.forLanguageTag("es-419"));
        try {
            var sender = mock(JavaMailSender.class);
            new SmtpOtpMailer(sender, SENDER).send(UUID.randomUUID(), RECIPIENT, "verify", "111111");
            var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
            verify(sender).send(sent.capture());
            assertThat(sent.getValue().getSubject()).isEqualTo("UPC-X · Verifica tu correo");
            assertThat(sent.getValue().getText()).contains("111111", "10 minutos");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    void theDeletionCodeSaysWhatItIsForInEachLanguage() {
        var sender = mock(JavaMailSender.class);
        LocaleContextHolder.setLocale(Locale.forLanguageTag("es-419"));
        try {
            new SmtpOtpMailer(sender, SENDER).send(UUID.randomUUID(), RECIPIENT, "delete", "111111");
            LocaleContextHolder.setLocale(Locale.US);
            new SmtpOtpMailer(sender, SENDER).send(UUID.randomUUID(), RECIPIENT, "delete", "222222");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
        var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender, times(2)).send(sent.capture());
        assertThat(sent.getAllValues().get(0).getSubject()).isEqualTo("UPC-X · Confirma la eliminación de tu cuenta");
        assertThat(sent.getAllValues().get(0).getText()).contains("111111", "10 minutos", "no se puede deshacer", "ignora este correo");
        assertThat(sent.getAllValues().get(1).getSubject()).isEqualTo("UPC-X · Confirm deleting your account");
        assertThat(sent.getAllValues().get(1).getText()).contains("222222", "10 minutes", "cannot be undone", "ignore this email");
    }

    private static ApplicationContextRunner context() {
        return new ApplicationContextRunner()
            .withUserConfiguration(SmtpOtpMailer.class, LogOtpMailer.class, HttpMailConfiguration.class)
            .withBean(JavaMailSender.class, () -> mock(JavaMailSender.class))
            .withPropertyValues("upcx.mail-from=" + SENDER);
    }

    private static void assertRefused(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class, error -> {
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(error.getReason()).isEqualTo(code);
            assertThat(error.getCause()).isNull();
        });
    }
}
