package pe.edu.upc.upcx.iam.application.internal;

import java.util.UUID;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.upc.upcx.iam.domain.model.aggregates.Student;
import pe.edu.upc.upcx.iam.domain.model.commands.UpdateProfileCommand;
import pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc.StudentRepository;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

@Service
public class ProfileService {
    private final StudentRepository students;

    public ProfileService(StudentRepository students) { this.students = students; }

    @Transactional
    public Student update(UUID student, UpdateProfileCommand profile) {
        students.lock(student);
        var previous = students.findById(student).orElseThrow(() -> DomainException.notFound("resource.not_found"));
        if (profile.paymentPhone() != null && !profile.paymentPhone().matches("[0-9]{9}")
            && !Objects.equals(previous.paymentPhone(), profile.paymentPhone())) {
            throw DomainException.invalid("profile.payment_phone_invalid");
        }
        students.updateProfile(student, profile);
        return students.findById(student).orElseThrow(() -> DomainException.notFound("resource.not_found"));
    }
}
