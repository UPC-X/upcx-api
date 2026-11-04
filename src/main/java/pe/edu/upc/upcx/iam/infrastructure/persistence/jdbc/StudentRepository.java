package pe.edu.upc.upcx.iam.infrastructure.persistence.jdbc;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pe.edu.upc.upcx.iam.domain.model.aggregates.Student;
import pe.edu.upc.upcx.iam.domain.model.commands.UpdateProfileCommand;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.PendingSignup;

@Repository
public class StudentRepository {
    // The provisional name an account shows until its owner chooses one: the local part of the address.
    private static final String PROVISIONAL_NAME = "left(split_part(email, '@', 1), 80)";
    private static final String DELETED_NAME = "Cuenta eliminada";
    private final JdbcClient db;

    public StudentRepository(JdbcClient db) { this.db = db; }

    public Optional<Student> findById(UUID id) {
        return db.sql("SELECT * FROM students WHERE id = ?").param(id).query(Student.class).optional();
    }

    public Optional<Student> findByEmailForUpdate(String email) {
        return db.sql("SELECT * FROM students WHERE email = ? FOR UPDATE").param(email).query(Student.class).optional();
    }

    public Optional<Student> findByEmail(String email) {
        return db.sql("SELECT * FROM students WHERE email = ?").param(email).query(Student.class).optional();
    }

    /** Serializes the first registration of an address, which has no row to lock yet. */
    public void lockEmail(String email) {
        db.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param(email).query().singleRow();
    }

    public void lock(UUID id) {
        db.sql("SELECT id FROM students WHERE id = ? FOR UPDATE").param(id).query().singleRow();
    }

    public void insertUnverified(UUID id, String email, String name) {
        db.sql("INSERT INTO students(id,email,name) VALUES (?,?,?)").params(id, email, name).update();
    }

    public boolean isVerified(UUID id) {
        return db.sql("SELECT verified FROM students WHERE id = ?").param(id).query(Boolean.class).single();
    }

    public boolean existsVerified(UUID id) {
        return db.sql("SELECT EXISTS (SELECT 1 FROM students WHERE id = ? AND verified)").param(id).query(Boolean.class).single();
    }

    public boolean hasPassword(UUID id) {
        return db.sql("SELECT password_hash IS NOT NULL FROM students WHERE id = ?").param(id).query(Boolean.class).single();
    }

    public void updatePassword(UUID id, String passwordHash) {
        db.sql("UPDATE students SET password_hash = ? WHERE id = ?").params(passwordHash, id).update();
    }

    public void verifyWithSignup(UUID id, PendingSignup signup) {
        db.sql("UPDATE students SET verified = true, name = ?, password_hash = ? WHERE id = ?")
            .params(signup.pendingName(), signup.pendingPasswordHash(), id).update();
    }

    public void verifyKeepingPassword(UUID id) {
        db.sql("UPDATE students SET verified = true, name = " + PROVISIONAL_NAME + " WHERE id = ?").param(id).update();
    }

    public void verifyWithoutPassword(UUID id) {
        db.sql("UPDATE students SET verified = true, name = " + PROVISIONAL_NAME + ", password_hash = NULL WHERE id = ?").param(id).update();
    }

    /** Frees the address and drops what identifies the owner. The placeholder is random because student ids are public. */
    public void anonymize(UUID id, UUID placeholder) {
        db.sql("UPDATE students SET email=?,name=?,password_hash=NULL,verified=false,campus=NULL,career=NULL,cycle=NULL,payment_phone=NULL,deleted_at=clock_timestamp() WHERE id=?")
            .params("deleted-" + placeholder + "@upc.edu.pe", DELETED_NAME, id).update();
    }

    public void updateProfile(UUID id, UpdateProfileCommand profile) {
        db.sql("UPDATE students SET name=?,campus=?,career=?,cycle=?,language=?,payment_phone=? WHERE id=?")
            .params(profile.name(), profile.campus(), profile.career(), profile.cycle(), profile.language(), profile.paymentPhone(), id).update();
    }
}
