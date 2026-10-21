package pe.edu.upc.upcx.shared.interfaces.rest;

import java.util.Map;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.exceptions.RateLimitExceededException;

/**
 * Every refusal leaves the API as {@code {"message": ..., "code": ...}}, where the code is the message key. Business
 * rules raise {@link DomainException}; sessions, throttling and unavailable providers raise
 * {@link ResponseStatusException} with a message key; malformed requests share one key.
 */
@RestControllerAdvice
public class ApiErrors {
    private final Messages messages;

    public ApiErrors(Messages messages) { this.messages = messages; }

    @ExceptionHandler(RateLimitExceededException.class)
    ResponseEntity<Map<String,String>> limited(RateLimitExceededException e) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", Long.toString(e.retryAfterSeconds()))
            .body(messages.error(e.getMessage()));
    }

    @ExceptionHandler(DomainException.class)
    ResponseEntity<Map<String,String>> rejected(DomainException e) {
        var status = switch (e.kind()) {
            case INVALID -> HttpStatus.BAD_REQUEST;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(messages.error(e.code()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String,String>> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(messages.error(e.getReason() == null ? "request.rejected" : e.getReason()));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, IllegalArgumentException.class, TypeMismatchException.class,
        HttpMessageNotReadableException.class})
    ResponseEntity<Map<String,String>> invalid(Exception e) {
        return ResponseEntity.badRequest().body(messages.error("request.invalid_fields"));
    }
}
