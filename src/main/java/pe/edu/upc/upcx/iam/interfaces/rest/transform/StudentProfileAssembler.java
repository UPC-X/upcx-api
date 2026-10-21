package pe.edu.upc.upcx.iam.interfaces.rest.transform;

import java.util.LinkedHashMap;
import java.util.Map;
import pe.edu.upc.upcx.iam.domain.model.aggregates.Student;

/** The private profile of the signed-in student. It never includes the password hash. */
public final class StudentProfileAssembler {
    private StudentProfileAssembler() {}

    public static Map<String,Object> toResource(Student s) {
        var profile = new LinkedHashMap<String,Object>();
        profile.put("id", s.id()); profile.put("email", s.email()); profile.put("name", s.name());
        profile.put("campus", s.campus()); profile.put("career", s.career()); profile.put("cycle", s.cycle());
        profile.put("language", s.language()); profile.put("payment_phone", s.paymentPhone());
        return profile;
    }
}
