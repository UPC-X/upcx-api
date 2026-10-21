package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

import java.math.BigDecimal;
import java.util.regex.Pattern;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/**
 * What the payer declares about a transfer: how they paid, how much, and the last characters of the operation
 * number. Each part is optional; the constructor restores stored receipts as they are, new ones go through {@link #of}.
 */
public record PaymentDetails(PaymentMethod method, BigDecimal amount, String reference) {
    // Plain soles with up to two decimals, as clients send them; eight digits cap it at 99999999.99.
    private static final Pattern AMOUNT = Pattern.compile("\\d{1,8}(\\.\\d{1,2})?");
    private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9]{1,4}");

    public static PaymentDetails of(String method, String amount, String reference) {
        return new PaymentDetails(blank(method) ? null : PaymentMethod.of(method.strip()), amount(amount),
            blank(reference) ? null : reference(reference.strip()));
    }

    private static BigDecimal amount(String value) {
        if (blank(value)) return null;
        var text = value.strip();
        if (!AMOUNT.matcher(text).matches()) throw DomainException.invalid("evidence.amount_invalid");
        var amount = new BigDecimal(text);
        if (amount.signum() == 0) throw DomainException.invalid("evidence.amount_invalid");
        return amount;
    }

    private static String reference(String value) {
        if (!REFERENCE.matcher(value).matches()) throw DomainException.invalid("evidence.reference_invalid");
        return value;
    }

    private static boolean blank(String value) { return value == null || value.isBlank(); }
}
