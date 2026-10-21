package pe.edu.upc.upcx.transactions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.edu.upc.upcx.testing.SyntheticTrades.terms;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.upcx.communication.application.internal.ConversationCommandService;
import pe.edu.upc.upcx.communication.application.internal.ConversationQueryService;
import pe.edu.upc.upcx.iam.domain.model.valueobjects.SessionToken;
import pe.edu.upc.upcx.iam.infrastructure.mail.OtpMailer;
import pe.edu.upc.upcx.marketplace.application.internal.ListingCommandService;
import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;
import pe.edu.upc.upcx.shared.domain.model.valueobjects.Pagination;
import pe.edu.upc.upcx.shared.infrastructure.persistence.jdbc.JdbcRows;
import pe.edu.upc.upcx.shared.interfaces.rest.ApiErrors;
import pe.edu.upc.upcx.testing.SyntheticTrades;
import pe.edu.upc.upcx.transactions.application.internal.DealCommandService;
import pe.edu.upc.upcx.transactions.application.internal.ReputationQueryService;
import pe.edu.upc.upcx.transactions.application.internal.ReviewCommandService;
import pe.edu.upc.upcx.transactions.domain.model.valueobjects.DealTerms;
import pe.edu.upc.upcx.transactions.interfaces.rest.DealController;

/** A conversation keeps every deal: one open at a time, the closed ones as history, and each step names its deal. */
@SpringBootTest(properties = "upcx.mail-provider=smtp")
class DealHistoryIntegrationTests {
    @Autowired ListingCommandService listings;
    @Autowired ConversationCommandService conversations;
    @Autowired ConversationQueryService inbox;
    @Autowired DealCommandService deals;
    @Autowired ReviewCommandService reviews;
    @Autowired ReputationQueryService reputation;
    @Autowired DealController controller;
    @Autowired ApiErrors errors;
    @Autowired PlatformTransactionManager transactions;
    @Autowired JdbcClient db;
    @MockitoBean OtpMailer mail;
    SyntheticTrades trades;
    ExecutorService workers;
    TransactionTemplate tx;
    UUID seller, buyer, outsider;

    @BeforeEach
    void createParticipants() {
        trades = new SyntheticTrades(db, listings, conversations, inbox);
        workers = Executors.newFixedThreadPool(2);
        tx = new TransactionTemplate(transactions);
        seller = trades.student(); buyer = trades.student(); outsider = trades.student();
    }

    @AfterEach
    void removeSyntheticData() throws InterruptedException {
        workers.shutdownNow();
        assertThat(workers.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        trades.clean();
    }

    @Test
    void aCancelledDealStaysAsHistoryWhileTheStudentsCoordinateAgain() {
        var conversation = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, conversation, terms("Biblioteca"));
        var first = currentDeal(conversation);
        deals.accept(seller, conversation, first, null);
        deals.cancel(seller, conversation, first, "  Me cruzo con un examen ");
        deals.propose(seller, conversation, terms("Patio"));

        var detail = inbox.detail(buyer, conversation);
        var history = history(detail);
        assertThat(history).extracting(deal -> deal.get("status")).containsExactly("proposed", "cancelled");
        assertThat(detail.get("deal")).isEqualTo(history.get(0));
        assertThat(history.get(1).get("id")).isEqualTo(first);
        assertThat(steps(history.get(1))).extracting(step -> step.get("type")).containsExactly("proposed", "accepted", "cancelled");
        assertThat(steps(history.get(1)).get(2)).containsEntry("actor_id", seller).containsEntry("reason", "Me cruzo con un examen");
        assertThat(steps(history.get(0))).extracting(step -> step.get("actor_id")).containsExactly(seller);
    }

    @Test
    void stepsWithoutADealOnlyActWhenTheConversationHasOne() {
        var conversation = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, conversation, terms("Biblioteca"));
        var first = currentDeal(conversation);
        deals.cancel(buyer, conversation, null, null);
        deals.propose(buyer, conversation, terms("Patio"));
        var second = currentDeal(conversation);

        assertConflict(() -> deals.accept(seller, conversation, null, null), "deal.id_required");
        assertConflict(() -> reviews.review(seller, conversation, null, 5, null), "deal.id_required");
        // A screen still showing the cancelled deal acts on it, never on the new one.
        assertConflict(() -> deals.accept(seller, conversation, first, null), "deal.closed");
        deals.cancel(seller, conversation, first, null);
        assertThat(JdbcRows.single(db, "SELECT status FROM deals WHERE id=?", second)).containsEntry("status", "proposed");
        assertThat(db.sql("SELECT count(*) FROM deal_events WHERE deal_id=? AND type='cancelled'").param(first).query(Integer.class).single()).isEqualTo(1);
        assertThatThrownBy(() -> deals.accept(seller, conversation, UUID.randomUUID(), null))
            .isInstanceOfSatisfying(DomainException.class, error -> assertThat(error.kind()).isEqualTo(DomainException.Kind.NOT_FOUND));

        deals.accept(seller, conversation, second, null);
        assertThat(JdbcRows.single(db, "SELECT status FROM deals WHERE id=?", second)).containsEntry("status", "agreed");
    }

    @Test
    void anAcceptanceOfTermsThatChangedSinceTheScreenShowedThemIsRefused() {
        var conversation = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, conversation, terms("Biblioteca"));
        var deal = currentDeal(conversation);
        deals.revise(buyer, conversation, deal, terms("Patio"));

        assertConflict(() -> deals.accept(seller, conversation, deal, 1), "deal.terms_changed");
        assertThat(JdbcRows.single(db, "SELECT status,revision FROM deals WHERE id=?", deal)).containsEntry("status", "proposed").containsEntry("revision", 2);
        deals.accept(seller, conversation, deal, 2);
        assertThat(JdbcRows.single(db, "SELECT status FROM deals WHERE id=?", deal)).containsEntry("status", "agreed");
    }

    @Test
    void cancellationsAndNoShowsCountTowardsTheLimitOfMeetingsThatFellThrough() {
        var conversation = trades.conversation(buyer, trades.listing(seller, false));
        for (var round = 0; round < 2; round++) {
            deals.propose(buyer, conversation, terms("Biblioteca"));
            deals.cancel(seller, conversation, currentDeal(conversation), null);
        }
        deals.propose(buyer, conversation, terms("Biblioteca"));
        var third = currentDeal(conversation);
        deals.accept(seller, conversation, third, null);
        db.sql("UPDATE deals SET meeting_at=now()-interval '1 hour' WHERE id=?").param(third).update();
        deals.reportNoShow(buyer, conversation, third);

        assertConflict(() -> deals.propose(buyer, conversation, terms("Biblioteca")), "deal.attempts_exhausted");
        assertThat(JdbcRows.single(db, "SELECT status,reserved_deal_id FROM listings WHERE id=(SELECT listing_id FROM conversations WHERE id=?)", conversation))
            .containsEntry("status", "available").containsEntry("reserved_deal_id", null);
        assertThat(reputation.studentProfile(seller, new Pagination(100, 0))).containsEntry("no_show_declarations", 1L);
        assertThat(reputation.studentProfile(buyer, new Pagination(100, 0))).containsEntry("no_show_declarations", 0L);
    }

    @Test
    void onlyOneOpenDealPerConversationAndFreeMeetingsAreAllowed() {
        var conversation = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, conversation, new DealTerms(BigDecimal.ZERO, "Monterrico", "Patio", OffsetDateTime.now().plusDays(1)));
        assertConflict(() -> deals.propose(seller, conversation, terms("Biblioteca")), "deal.exists");
        assertThat(JdbcRows.single(db, "SELECT price FROM deals WHERE id=?", currentDeal(conversation)).get("price")).isEqualTo(new BigDecimal("0.00"));
    }

    @Test
    void outsidersTakeNoStepOnTheDeal() {
        var conversation = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, conversation, terms("Biblioteca"));
        var deal = currentDeal(conversation);
        for (Executable step : List.<Executable>of(
                () -> deals.accept(outsider, conversation, deal, null),
                () -> deals.cancel(outsider, conversation, deal, null),
                () -> deals.reportNoShow(outsider, conversation, deal),
                () -> deals.propose(outsider, conversation, terms("Patio")))) {
            assertThatThrownBy(step::execute).isInstanceOfSatisfying(DomainException.class,
                error -> assertThat(error.kind()).isEqualTo(DomainException.Kind.FORBIDDEN));
        }
        assertThat(JdbcRows.single(db, "SELECT status FROM deals WHERE id=?", deal)).containsEntry("status", "proposed");
    }

    @Test
    void aContinuousOfferServesSeveralBuyersAndRepeatedPurchasesWithoutReservingOrSelling() {
        var listing = trades.listing(seller, true);
        var first = trades.conversation(buyer, listing);
        var other = trades.conversation(outsider, listing);
        deals.propose(buyer, first, terms("Biblioteca"));
        deals.propose(outsider, other, terms("Patio"));
        deals.accept(seller, other, currentDeal(other), null);
        var purchase = currentDeal(first);
        deals.accept(seller, first, purchase, null);
        deals.confirm(buyer, first, purchase);
        deals.confirm(seller, first, purchase);
        reviews.review(buyer, first, purchase, 2, null);

        deals.propose(buyer, first, terms("Biblioteca"));
        var again = currentDeal(first);
        deals.accept(seller, first, again, null);
        deals.confirm(seller, first, again);
        deals.confirm(buyer, first, again);
        reviews.review(buyer, first, again, 5, "  ");
        assertConflict(() -> reviews.review(buyer, first, again, 4, "Otra vez"), "review.duplicate");
        reviews.review(seller, first, purchase, 4, "Puntual");

        assertThat(JdbcRows.single(db, "SELECT status,reserved_deal_id,continuous FROM listings WHERE id=?", listing))
            .containsEntry("status", "available").containsEntry("reserved_deal_id", null).containsEntry("continuous", true);
        var profile = reputation.studentProfile(seller, new Pagination(100, 0));
        // Two purchases from the same buyer count once, with their latest review.
        assertThat(profile).containsEntry("review_count", 1L).containsEntry("sales_count", 2L);
        assertThat(profile.get("rating")).isEqualTo(new BigDecimal("5.00"));
        assertThat(profile.get("rating_breakdown")).isEqualTo(Map.of("1", 0L, "2", 0L, "3", 0L, "4", 0L, "5", 1L));
        assertThat(rows(profile.get("reviews"))).singleElement().satisfies(review -> assertThat(review).containsEntry("comment", null));
        assertThat(reputation.history(buyer, "buying", new Pagination(100, 0))).hasSize(2);
        assertThat(history(inbox.detail(buyer, first))).extracting(deal -> deal.get("holds_reservation")).containsOnly(false);
    }

    @Test
    void twoBuyersRacingForASingleItemLeaveItReservedForOne() throws Exception {
        var listing = trades.listing(seller, false);
        var first = trades.conversation(buyer, listing);
        var second = trades.conversation(outsider, listing);
        deals.propose(buyer, first, terms("Biblioteca"));
        deals.propose(outsider, second, terms("Patio"));
        var dealOne = currentDeal(first);
        var dealTwo = currentDeal(second);
        var application = "synthetic-deal-" + UUID.randomUUID();
        var accepts = new ArrayList<Future<Object>>();

        tx.executeWithoutResult(status -> {
            db.sql("SELECT id FROM listings WHERE id=? FOR UPDATE").param(listing).query().singleRow();
            accepts.add(trades.racing(workers, tx, application, () -> { deals.accept(seller, first, dealOne, null); return dealOne; }));
            accepts.add(trades.racing(workers, tx, application, () -> { deals.accept(seller, second, dealTwo, null); return dealTwo; }));
            trades.waitForBlocked(application, 2);
        });

        var agreed = new ArrayList<Object>();
        var refused = new ArrayList<Throwable>();
        for (var accept : accepts) {
            try {
                agreed.add(accept.get(15, TimeUnit.SECONDS));
            } catch (ExecutionException e) {
                refused.add(e.getCause());
            }
        }
        assertThat(agreed).hasSize(1);
        assertThat(refused).singleElement().isInstanceOfSatisfying(DomainException.class,
            error -> assertThat(error.code()).isEqualTo("deal.reserved_elsewhere"));
        assertThat(JdbcRows.single(db, "SELECT status,reserved_deal_id FROM listings WHERE id=?", listing))
            .containsEntry("status", "reserved").containsEntry("reserved_deal_id", agreed.get(0));
    }

    @Test
    void twoBuyersRacingForAContinuousOfferBothAgree() throws Exception {
        var listing = trades.listing(seller, true);
        var first = trades.conversation(buyer, listing);
        var second = trades.conversation(outsider, listing);
        deals.propose(buyer, first, terms("Biblioteca"));
        deals.propose(outsider, second, terms("Patio"));
        var dealOne = currentDeal(first);
        var dealTwo = currentDeal(second);
        var application = "synthetic-deal-" + UUID.randomUUID();
        var accepts = new ArrayList<Future<Object>>();

        tx.executeWithoutResult(status -> {
            db.sql("SELECT id FROM listings WHERE id=? FOR UPDATE").param(listing).query().singleRow();
            accepts.add(trades.racing(workers, tx, application, () -> { deals.accept(seller, first, dealOne, null); return dealOne; }));
            accepts.add(trades.racing(workers, tx, application, () -> { deals.accept(seller, second, dealTwo, null); return dealTwo; }));
            trades.waitForBlocked(application, 2);
        });

        for (var accept : accepts) accept.get(15, TimeUnit.SECONDS);
        assertThat(db.sql("SELECT status FROM deals WHERE id IN (?,?)").params(dealOne, dealTwo).query(String.class).list()).containsOnly("agreed");
        assertThat(JdbcRows.single(db, "SELECT status FROM listings WHERE id=?", listing)).containsEntry("status", "available");
    }

    @Test
    void stepsWithoutBodyKeepWorkingAndErrorsCarryTheirCode() throws Exception {
        var conversation = trades.conversation(buyer, trades.listing(seller, false));
        deals.propose(buyer, conversation, terms("Biblioteca"));
        var mvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(errors).build();
        var token = session(seller);
        var path = "/api/conversations/" + conversation + "/deal";

        mvc.perform(post(path + "/accept").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.deal.status").value("agreed"))
            .andExpect(jsonPath("$.deal.holds_reservation").value(true)).andExpect(jsonPath("$.continuous").value(false));
        mvc.perform(post(path + "/no-show").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("deal.no_show_too_early"));
        mvc.perform(post(path + "/cancel").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"dealId\":\"no-es-un-uuid\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("request.invalid_fields"));
        mvc.perform(post(path + "/cancel").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"" + "x".repeat(301) + "\"}"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("request.invalid_fields"));
        mvc.perform(post(path + "/cancel").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Ya no lo necesito\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.deal.status").value("cancelled"))
            .andExpect(jsonPath("$.deal.events[2].reason").value("Ya no lo necesito"))
            .andExpect(jsonPath("$.deal_history.length()").value(1));
    }

    private UUID currentDeal(UUID conversation) {
        return db.sql("SELECT id FROM deals WHERE conversation_id=? ORDER BY created_at DESC,id DESC LIMIT 1").param(conversation).query(UUID.class).single();
    }

    private static List<Map<String, Object>> history(Map<String, Object> detail) { return rows(detail.get("deal_history")); }

    private static List<Map<String, Object>> steps(Map<String, Object> deal) { return rows(deal.get("events")); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Object value) { return (List<Map<String, Object>>) value; }

    private String session(UUID student) {
        var token = UUID.randomUUID().toString();
        db.sql("INSERT INTO sessions(token_hash,student_id,expires_at) VALUES (?,?,now()+interval '1 hour')")
            .params(new SessionToken(token).digest(), student).update();
        return token;
    }

    private static void assertConflict(Executable step, String code) {
        assertThatThrownBy(step::execute).isInstanceOfSatisfying(DomainException.class, error -> {
            assertThat(error.kind()).isEqualTo(DomainException.Kind.CONFLICT);
            assertThat(error.code()).isEqualTo(code);
        });
    }
}
