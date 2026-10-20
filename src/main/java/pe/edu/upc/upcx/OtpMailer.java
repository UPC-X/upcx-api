package pe.edu.upc.upcx;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

interface OtpMailer {
    void send(UUID challengeId, String recipient, String purpose, String code);

    static String subject(String purpose) {
        return "UPC-X · " + switch (purpose) {
            case "verify" -> "Verifica tu correo";
            case "login" -> "Tu código de acceso";
            default -> "Recupera tu acceso";
        };
    }

    static String text(String code) {
        return "Tu código UPC-X es: " + code + "\nVence en 10 minutos. No lo compartas."
            + "\nSi no lo pediste, ignora este correo: sin este código nadie puede usar tu cuenta.";
    }

    static ResponseStatusException unavailable() {
        // Provider responses can contain credentials or personal data; never expose them.
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
            "No se pudo enviar el código. Inténtalo de nuevo en unos minutos.");
    }
}
