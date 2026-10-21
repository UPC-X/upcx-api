package pe.edu.upc.upcx.iam.domain.model.valueobjects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

class CredentialValueObjectsTest {
    @Test
    void institutionalEmailsAreNormalized() {
        var email = InstitutionalEmail.of("  Ana.Perez@UPC.edu.pe ");
        assertThat(email.value()).isEqualTo("ana.perez@upc.edu.pe");
        assertThat(email.provisionalName()).isEqualTo("ana.perez");
        assertThat(InstitutionalEmail.of("a".repeat(90) + "@upc.edu.pe").provisionalName()).hasSize(80);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ana@gmail.com", "ana@upc.edu.pe.example.test", "ana@alumnos.upc.edu.pe", "ana perez@upc.edu.pe"})
    void onlyTheExactUpcDomainHoldsAnAccount(String address) {
        assertThatThrownBy(() -> InstitutionalEmail.of(address)).isInstanceOfSatisfying(DomainException.class,
            error -> assertThat(error.code()).isEqualTo("auth.email_not_institutional"));
    }

    @Test
    void passwordsFitWhatBcryptReads() {
        assertThat(new Password("123456789012").toString()).doesNotContain("1234");
        assertThatThrownBy(() -> new Password("12345678901")).isInstanceOf(DomainException.class);
        // 40 two-byte letters are 80 bytes: BCrypt would silently ignore the last eight.
        assertThatThrownBy(() -> new Password("ñ".repeat(40))).isInstanceOf(DomainException.class);
    }

    @Test
    void sessionTokensAreRandomAndStoredOnlyAsADigest() {
        var random = new SecureRandom();
        var token = SessionToken.generate(random);
        assertThat(token.value()).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(token.digest()).hasSize(64).isEqualTo(new SessionToken(token.value()).digest());
        assertThat(SessionToken.generate(random).value()).isNotEqualTo(token.value());
        assertThat(token.toString()).doesNotContain(token.value());
    }
}
