package pe.edu.upc.upcx.shared.interfaces.rest;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * Every refusal leaves the API as {@code {"message": ...}}. Business rules raise {@link DomainException};
 * sessions, throttling and unavailable providers raise {@link ResponseStatusException} with a message key.
 */
@RestControllerAdvice
public class ApiErrors {
    private final Messages messages;

    public ApiErrors(Messages messages) { this.messages = messages; }

    @ExceptionHandler(DomainException.class)
    ResponseEntity<Map<String,String>> rejected(DomainException e) {
        var status = switch (e.kind()) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(messages.body(e.code()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String,String>> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(messages.body(e.getReason() == null ? "request.rejected" : e.getReason()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, IllegalArgumentException.class})
    ResponseEntity<Map<String,String>> invalid(Exception e) {
        return ResponseEntity.badRequest().body(messages.body("request.invalid_fields"));
    }
}
