package pe.edu.upc.upcx.acceptance;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import com.jayway.jsonpath.JsonPath;
import io.cucumber.java.After;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import pe.edu.upc.upcx.iam.application.internal.AuthService;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import tools.jackson.databind.json.JsonMapper;

/** The students of a scenario, what they asked the API through its real security chain, and the rows to remove after it. */
public class ScenarioWorld {
    /** The language web and mobile will declare, so the expected texts survive the switch to English by default. */
    static final Locale LANGUAGE = Locale.forLanguageTag("es-419");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    record Student(UUID id, String token) {}

    private final MockMvc mvc;
    private final JdbcClient db;
    private final AuthService auth;
    private final MessageSource messages;
    private final Map<String, Student> students = new LinkedHashMap<>();
    private final List<String> registeredEmails = new ArrayList<>();
    private final List<UUID> listings = new ArrayList<>();
    private final List<UUID> guestTickets = new ArrayList<>();
    private MvcResult last;

    public ScenarioWorld(WebApplicationContext context, JdbcClient db, AuthService auth, MessageSource messages) {
        this.mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        this.db = db;
        this.auth = auth;
        this.messages = messages;
    }

    /** A verified student with an open mobile session, created the first time a scenario names them. */
    Student student(String name) {
        return students.computeIfAbsent(name, unused -> {
            var id = UUID.randomUUID();
            db.sql("INSERT INTO students(id,email,name,verified,campus) VALUES (?,?,?,true,'Monterrico')")
                .params(id, "bdd-" + id + "@upc.edu.pe", name + " (dato sintético)").update();
            SyntheticTrades.acceptTerms(db, id);
            return new Student(id, auth.createSession(id));
        });
    }

    /** A listing photo already uploaded by the student; the bytes do not matter to these scenarios. */
    UUID photo(String owner) {
        var image = UUID.randomUUID();
        db.sql("INSERT INTO images(id,owner_id,content_type,object_key) VALUES (?,?,'image/jpeg',?)")
            .params(image, student(owner).id(), image + ".jpg").update();
        return image;
    }

    void call(HttpMethod method, String path, String actor, Map<String, ?> body) throws Exception {
        var request = MockMvcRequestBuilders.request(method, path)
            .header("X-UPCX-Client", "mobile")
            .header("Accept-Language", LANGUAGE.toLanguageTag());
        if (actor != null) request.header("Authorization", "Bearer " + student(actor).token());
        if (body != null) request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body));
        last = mvc.perform(request).andReturn();
    }

    /** A multipart request, as clients send receipts: the file plus text fields. */
    void upload(String path, String actor, MockMultipartFile file, Map<String, String> fields) throws Exception {
        var request = MockMvcRequestBuilders.multipart(path).file(file)
            .header("X-UPCX-Client", "mobile")
            .header("Accept-Language", LANGUAGE.toLanguageTag());
        fields.forEach(request::param);
        if (actor != null) request.header("Authorization", "Bearer " + student(actor).token());
        last = mvc.perform(request).andReturn();
    }

    int status() { return last.getResponse().getStatus(); }

    String header(String name) { return last.getResponse().getHeader(name); }

    <T> T json(String path) throws Exception {
        return JsonPath.read(last.getResponse().getContentAsString(StandardCharsets.UTF_8), path);
    }

    String message() throws Exception { return json("$.message"); }

    /** The text a student reads for a message key, in the language the scenarios declare. */
    String text(String key) { return messages.getMessage(key, null, LANGUAGE); }

    void registered(String email) { registeredEmails.add(email); }

    void published(UUID listing) { listings.add(listing); }

    void guestTicket(String id) { guestTickets.add(UUID.fromString(id)); }

    @After
    public void removeSyntheticData() {
        for (var id : guestTickets) db.sql("DELETE FROM support_tickets WHERE id=? AND student_id IS NULL").param(id).update();
        for (var listing : listings) {
            db.sql("UPDATE listings SET reserved_deal_id=NULL WHERE id=?").param(listing).update();
            db.sql("DELETE FROM reviews WHERE deal_id IN (SELECT d.id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=?)").param(listing).update();
            db.sql("DELETE FROM deal_events WHERE deal_id IN (SELECT d.id FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=?)").param(listing).update();
            // Corrections point at the receipt they correct, so they go first.
            db.sql("DELETE FROM payment_evidences WHERE replaces_id IS NOT NULL AND conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM payment_evidences WHERE conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM deals WHERE conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM messages WHERE conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM conversation_reads WHERE conversation_id IN (SELECT id FROM conversations WHERE listing_id=?)").param(listing).update();
            db.sql("DELETE FROM conversations WHERE listing_id=?").param(listing).update();
            db.sql("DELETE FROM listings WHERE id=?").param(listing).update();
        }
        for (var student : students.values()) {
            db.sql("DELETE FROM sessions WHERE student_id=?").param(student.id()).update();
            db.sql("DELETE FROM images WHERE owner_id=?").param(student.id()).update();
            db.sql("DELETE FROM students WHERE id=?").param(student.id()).update();
        }
        for (var email : registeredEmails) {
            db.sql("DELETE FROM sessions WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
            db.sql("DELETE FROM challenges WHERE student_id IN (SELECT id FROM students WHERE email=?)").param(email).update();
            db.sql("DELETE FROM students WHERE email=?").param(email).update();
        }
    }
}
