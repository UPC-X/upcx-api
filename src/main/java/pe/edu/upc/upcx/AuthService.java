package pe.edu.upc.upcx;

import static pe.edu.upc.upcx.ApiErrors.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;

@Service
class AuthService {
    private final JdbcClient db;
    private final OtpMailer mail;
    private final SecureRandom random = new SecureRandom();
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(12);
    private final String dummyHash = passwords.encode("invalid-account-timing-pad");
    record Student(UUID id, String email, String name, String passwordHash, boolean verified,
        String campus, String career, String cycle, String language, String paymentPhone) {}
    record Challenge(UUID id, UUID studentId, String secretHash, Instant expiresAt, int attempts, boolean used,
        String pendingName, String pendingPasswordHash) {}
    // What a sign-up typed; it reaches the account only when its own challenge is completed.
    record Pending(String pendingName, String pendingPasswordHash) {}
    AuthService(JdbcClient db, OtpMailer mail) {
        this.db = db; this.mail = mail;
    }
    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    String email(String value) {
        var result = value.strip().toLowerCase(Locale.ROOT);
        if (result.length() > 254 || !result.matches("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@upc\\.edu\\.pe")) throw bad("Usa tu correo @upc.edu.pe.");
        return result;
    }
    void password(String value) {
        if (value.length() < 12 || value.getBytes(StandardCharsets.UTF_8).length > 72) throw bad("La contraseña debe tener al menos 12 caracteres y hasta 72 bytes.");
    }
    Optional<Student> find(String email) {
        return db.sql("SELECT * FROM students WHERE email = ?").param(email).query(Student.class).optional();
    }
    Optional<Student> findLocked(String email) {
        return db.sql("SELECT * FROM students WHERE email = ? FOR UPDATE").param(email).query(Student.class).optional();
    }
    @Transactional
    UUID register(String address, String name, String password) {
        password(password);
        var normalized = email(address);
        // Lock also covers concurrent first registration for the same email.
        db.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param(normalized).query().singleRow();
        var existing = findLocked(normalized);
        if (existing.isPresent() && existing.get().verified()) throw conflict("Cuenta registrada. Inicia sesión o solicita recuperar el acceso.");
        // Nobody owns an unverified account yet, so the mailbox owner can always register it again.
        var pending = new Pending(name.strip(), passwords.encode(password));
        if (existing.isPresent()) {
            throttle(existing.get().id());
            return send(existing.get().id(), normalized, "verify", pending);
        }
        var id = UUID.randomUUID();
        db.sql("INSERT INTO students(id,email,name) VALUES (?,?,?)").params(id, normalized, provisionalName(normalized)).update();
        return send(id, normalized, "verify", pending);
    }
    @Transactional
    UUID request(String address, String purpose) {
        return request(address, purpose, null);
    }
    @Transactional
    UUID request(String address, String purpose, UUID previous) {
        var normalized = email(address);
        var student = findLocked(normalized);
        if (student.isEmpty() || (purpose.equals("verify") && student.get().verified())) return UUID.randomUUID();
        throttle(student.get().id());
        // Only the client that holds the sign-up challenge can carry its name and password to a new code.
        var pending = previous == null || !purpose.equals("verify") ? null
            : db.sql("SELECT pending_name, pending_password_hash FROM challenges WHERE id = ? AND student_id = ? AND purpose = 'verify' AND pending_password_hash IS NOT NULL")
                .params(previous, student.get().id()).query(Pending.class).optional().orElse(null);
        return send(student.get().id(), normalized, purpose, pending);
    }
    void throttle(UUID student) {
        var recent = db.sql("SELECT count(*) FROM challenges WHERE student_id = ? AND created_at > now() - interval '1 minute'")
            .param(student).query(Integer.class).single();
        if (recent > 0) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Espera un minuto antes de solicitar otro código.");
    }
    @Transactional
    UUID requestLoginCode(String address) {
        var normalized = email(address);
        // Same lock as registration: concurrent first requests for one email must not both insert the account.
        db.sql("SELECT pg_advisory_xact_lock(hashtext(?))").param(normalized).query().singleRow();
        var student = findLocked(normalized);
        if (student.isEmpty()) {
            var id = UUID.randomUUID();
            db.sql("INSERT INTO students(id,email,name) VALUES (?,?,?)").params(id, normalized, provisionalName(normalized)).update();
            return send(id, normalized, "login");
        }
        throttle(student.get().id());
        return send(student.get().id(), normalized, "login");
    }
    static String provisionalName(String email) {
        var local = email.substring(0, email.indexOf('@'));
        return local.length() > 80 ? local.substring(0, 80) : local;
    }
    UUID send(UUID student, String email, String purpose) {
        return send(student, email, purpose, null);
    }
    UUID send(UUID student, String email, String purpose, Pending pending) {
        // All account operations lock the student before touching any challenge.
        db.sql("SELECT id FROM students WHERE id = ? FOR UPDATE").param(student).query().singleRow();
        var id = UUID.randomUUID();
        var code = String.format("%06d", random.nextInt(1_000_000));
        db.sql("UPDATE challenges SET used = true WHERE student_id = ? AND purpose = ?").params(student, purpose).update();
        db.sql("INSERT INTO challenges(id,student_id,purpose,secret_hash,expires_at,pending_name,pending_password_hash) VALUES (?,?,?,?,now() + interval '10 minutes',?,?)")
            .params(id, student, purpose, passwords.encode(code),
                pending == null ? null : pending.pendingName(), pending == null ? null : pending.pendingPasswordHash()).update();
        mail.send(id, email, purpose, code);
        return id;
    }
    // Failed attempts must commit; do not roll back this transaction for rejected codes.
    @Transactional(noRollbackFor = ResponseStatusException.class)
    UUID verify(UUID id, String code, String purpose, String newPassword) {
        if (purpose.equals("reset")) password(newPassword);
        var student = db.sql("SELECT student_id FROM challenges WHERE id = ? AND purpose = ?")
            .params(id, purpose).query(UUID.class).optional().orElseThrow(() -> bad("Código inválido o vencido."));
        db.sql("SELECT id FROM students WHERE id = ? FOR UPDATE").param(student).query().singleRow();
        var c = db.sql("SELECT * FROM challenges WHERE id = ? AND purpose = ? FOR UPDATE")
            .params(id, purpose).query(Challenge.class).optional().orElseThrow(() -> bad("Código inválido o vencido."));
        if (c.used() || c.attempts() >= 5 || c.expiresAt().isBefore(Instant.now())) throw bad("Código inválido o vencido. Solicita uno nuevo.");
        db.sql("UPDATE challenges SET attempts = attempts + 1 WHERE id = ?").param(id).update();
        if (!passwords.matches(code, c.secretHash())) throw bad("Código inválido o vencido.");
        db.sql("UPDATE challenges SET used = true WHERE id = ?").param(id).update();
        var verified = db.sql("SELECT verified FROM students WHERE id = ?").param(c.studentId()).query(Boolean.class).single();
        if (purpose.equals("reset")) {
            db.sql("UPDATE students SET password_hash = ? WHERE id = ?").params(passwords.encode(newPassword), c.studentId()).update();
            db.sql("DELETE FROM sessions WHERE student_id = ?").param(c.studentId()).update();
        }
        if (!verified) claim(c, purpose);
        return c.studentId();
    }
    // First proof of the mailbox. Whatever an unverified sign-up typed survives only if this is its
    // own challenge; otherwise someone else may have typed it, so the owner starts clean.
    void claim(Challenge c, String purpose) {
        var provisional = "left(split_part(email, '@', 1), 80)";
        if (purpose.equals("verify") && c.pendingPasswordHash() != null)
            db.sql("UPDATE students SET verified = true, name = ?, password_hash = ? WHERE id = ?")
                .params(c.pendingName(), c.pendingPasswordHash(), c.studentId()).update();
        else if (purpose.equals("reset"))
            db.sql("UPDATE students SET verified = true, name = " + provisional + " WHERE id = ?").param(c.studentId()).update();
        else
            db.sql("UPDATE students SET verified = true, name = " + provisional + ", password_hash = NULL WHERE id = ?").param(c.studentId()).update();
        // Codes requested by anyone before the owner proved the mailbox stop working.
        db.sql("UPDATE challenges SET used = true WHERE student_id = ? AND NOT used").param(c.studentId()).update();
    }
    boolean hasPassword(UUID student) {
        return db.sql("SELECT password_hash IS NOT NULL FROM students WHERE id = ?").param(student).query(Boolean.class).single();
    }
    // Possessing the emailed code proves ownership; verification and the session commit together.
    @Transactional(noRollbackFor = ResponseStatusException.class)
    String loginWithCode(UUID id, String code) {
        return createSession(verify(id, code, "login", null));
    }
    @Transactional
    String login(String address, String password) {
        // Serialize password validation and session creation with password resets.
        var student = findLocked(email(address));
        var matches = passwords.matches(password, student.map(Student::passwordHash).orElse(dummyHash));
        if (!matches || student.isEmpty() || !student.get().verified()) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Credenciales incorrectas o correo sin verificar.");
        return createSession(student.get().id());
    }
    String createSession(UUID studentId) {
        var bytes = new byte[32]; random.nextBytes(bytes);
        var token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.sql("INSERT INTO sessions(token_hash,student_id,expires_at) VALUES (?,?,now() + interval '12 hours')")
            .params(hash(token), studentId).update();
        return token;
    }
    String token(HttpServletRequest req) {
        var header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) return header.substring(7);
        if (req.getCookies() != null) for (var cookie : req.getCookies()) if (cookie.getName().equals("upcx_session")) return cookie.getValue();
        return "";
    }
    Student current(HttpServletRequest req) {
        return db.sql("SELECT s.* FROM students s JOIN sessions t ON t.student_id=s.id WHERE t.token_hash=? AND t.expires_at>now() AND s.verified")
            .param(hash(token(req))).query(Student.class).optional()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Inicia sesión para continuar."));
    }
    void logout(HttpServletRequest req) { db.sql("DELETE FROM sessions WHERE token_hash=?").param(hash(token(req))).update(); }
    Map<String,Object> profile(Student s) {
        var profile = new LinkedHashMap<String,Object>();
        profile.put("id", s.id()); profile.put("email", s.email()); profile.put("name", s.name());
        profile.put("campus", s.campus()); profile.put("career", s.career()); profile.put("cycle", s.cycle());
        profile.put("language", s.language()); profile.put("payment_phone", s.paymentPhone());
        return profile;
    }
}
