package pe.edu.upc.upcx.iam.domain.model.commands;

import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Campus;

/** The editable part of a profile. Blank optional fields are cleared rather than stored as empty text. */
public record UpdateProfileCommand(String name, String campus, String career, String cycle, String language, String paymentPhone) {
    public UpdateProfileCommand {
        name = name.strip();
        campus = blankToNull(campus);
        if (campus != null && !Campus.isValid(campus)) throw DomainException.invalid("profile.campus_invalid");
        career = blankToNull(career);
        cycle = blankToNull(cycle);
        paymentPhone = blankToNull(paymentPhone);
    }

    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.strip(); }
}
