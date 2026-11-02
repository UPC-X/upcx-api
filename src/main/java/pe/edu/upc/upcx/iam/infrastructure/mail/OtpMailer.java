package pe.edu.upc.upcx.iam.infrastructure.mail;

import java.util.Locale;
import java.util.UUID;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public interface OtpMailer {
    /** Sends one plain-text message, or fails with a controlled 503 that carries no provider details. */
    void deliver(String key, String recipient, String subject, String text);

    default void send(UUID challengeId, String recipient, String purpose, String code) {
        var locale = locale();
        deliver("upcx-otp/" + challengeId, recipient, subject(purpose, locale), "delete".equals(purpose) ? deletionText(code, locale) : text(code, locale));
    }

    /** The request language, or English when the mail is not tied to a request. */
    static Locale locale() {
        return LocaleContextHolder.getLocaleContext() == null ? Locale.US : LocaleContextHolder.getLocale();
    }

    static boolean spanish(Locale locale) {
        return locale != null && "es".equals(locale.getLanguage());
    }

    static String subject(String purpose, Locale locale) {
        var es = spanish(locale);
        var title = switch (purpose) {
            case "verify" -> es ? "Verifica tu correo" : "Verify your email";
            case "login" -> es ? "Tu código de acceso" : "Your access code";
            case "delete" -> es ? "Confirma la eliminación de tu cuenta" : "Confirm deleting your account";
            default -> es ? "Recupera tu acceso" : "Recover your access";
        };
        return "UPC-X · " + title;
    }

    static String text(String code, Locale locale) {
        return spanish(locale)
            ? "Tu código UPC-X es: " + code + "\nVence en 10 minutos. No lo compartas."
                + "\nSi no lo pediste, ignora este correo: sin este código nadie puede usar tu cuenta."
            : "Your UPC-X code is: " + code + "\nIt expires in 10 minutes. Do not share it."
                + "\nIf you did not request it, ignore this email: without this code nobody can use your account.";
    }

    static String deletionText(String code, Locale locale) {
        return spanish(locale)
            ? "Tu código para eliminar tu cuenta de UPC-X es: " + code + "\nVence en 10 minutos. No lo compartas. La eliminación no se puede deshacer."
                + "\nSi no lo pediste, ignora este correo y cambia tu contraseña: sin este código nadie puede eliminar tu cuenta."
            : "Your code to delete your UPC-X account is: " + code + "\nIt expires in 10 minutes. Do not share it. Deletion cannot be undone."
                + "\nIf you did not request it, ignore this email and change your password: without this code nobody can delete your account.";
    }

    static ResponseStatusException unavailable() {
        // Provider responses can contain credentials or personal data; never expose them.
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "mail.unavailable");
    }
}
