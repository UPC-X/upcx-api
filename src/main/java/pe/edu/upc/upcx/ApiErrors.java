package pe.edu.upc.upcx;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
class ApiErrors {
    static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
    static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
    @ExceptionHandler(ResponseStatusException.class)
    org.springframework.http.ResponseEntity<?> status(ResponseStatusException e) {
        return org.springframework.http.ResponseEntity.status(e.getStatusCode())
            .body(Map.of("message", e.getReason() == null ? "Solicitud rechazada" : e.getReason()));
    }
    @ExceptionHandler({MethodArgumentNotValidException.class, IllegalArgumentException.class})
    org.springframework.http.ResponseEntity<?> invalid(Exception e) {
        return org.springframework.http.ResponseEntity.badRequest().body(Map.of("message", "Revisa los campos y sus límites."));
    }
}
