package pe.edu.upc.upcx.shared.interfaces.rest;

import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/** Message keys in the language resolved for the current request. Unknown keys are returned as they are. */
@Component
public class Messages {
    private final MessageSource source;

    public Messages(MessageSource source) { this.source = source; }

    public String get(String code) { return source.getMessage(code, null, code, LocaleContextHolder.getLocale()); }

    /** A {@code {"message": ...}} body, the shape every confirmation and error of the API shares. */
    public Map<String,String> body(String code) { return Map.of("message", get(code)); }
}
