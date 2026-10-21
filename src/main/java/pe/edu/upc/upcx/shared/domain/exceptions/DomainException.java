package pe.edu.upc.upcx.shared.domain.exceptions;

/**
 * A business rule refused the request. The code is a message key: the REST layer turns the kind into an
 * HTTP status and the code into a message in the client's language, so the domain stays free of both.
 */
public class DomainException extends RuntimeException {
    public enum Kind { INVALID, FORBIDDEN, NOT_FOUND, CONFLICT }

    private final Kind kind;
    private final String code;

    public DomainException(Kind kind, String code) {
        super(code);
        this.kind = kind;
        this.code = code;
    }

    public static DomainException invalid(String code) { return new DomainException(Kind.INVALID, code); }
    public static DomainException forbidden(String code) { return new DomainException(Kind.FORBIDDEN, code); }
    public static DomainException notFound(String code) { return new DomainException(Kind.NOT_FOUND, code); }
    public static DomainException conflict(String code) { return new DomainException(Kind.CONFLICT, code); }

    public Kind kind() { return kind; }
    public String code() { return code; }
}
