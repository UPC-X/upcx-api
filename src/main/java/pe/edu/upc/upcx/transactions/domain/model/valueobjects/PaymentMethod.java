package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** How a student says they paid. Students on campus mostly transfer with Yape or Plin. */
public enum PaymentMethod {
    YAPE("yape"), PLIN("plin"), OTHER("other");

    private final String value;

    PaymentMethod(String value) { this.value = value; }

    public String value() { return value; }

    public static PaymentMethod of(String value) {
        for (var method : values()) if (method.value.equals(value)) return method;
        throw DomainException.invalid("evidence.method_invalid");
    }
}
