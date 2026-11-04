package pe.edu.upc.upcx.iam.interfaces.rest.transform;

import java.util.LinkedHashMap;
import java.util.Map;
import pe.edu.upc.upcx.iam.domain.model.aggregates.Student;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.CurrentTerms;

/** The private profile of the signed-in student. It never includes the password hash. */
public final class StudentProfileAssembler {
    private StudentProfileAssembler() {}

    public static Map<String,Object> toResource(Student s, boolean termsAccepted) {
        var profile = new LinkedHashMap<String,Object>();
        profile.put("id", s.id()); profile.put("email", s.email()); profile.put("name", s.name());
        profile.put("campus", s.campus()); profile.put("career", s.career()); profile.put("cycle", s.cycle());
        profile.put("language", s.language()); profile.put("payment_phone", s.paymentPhone());
        profile.put("terms_version", CurrentTerms.VERSION); profile.put("terms_accepted", termsAccepted);
        return profile;
    }
}
