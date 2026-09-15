package pe.edu.upc.upcx;

import static pe.edu.upc.upcx.ApiErrors.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class Marketplace {
    final JdbcClient db;
    static final List<String> CAMPUSES = List.of("Monterrico", "San Miguel", "San Isidro", "Villa");
    static final List<String> CATEGORIES = List.of("Tecnología", "Libros", "Ropa", "Otros");
    Marketplace(JdbcClient db) { this.db = db; }
    Map<String,Object> row(String sql, Object... args) {
        return db.sql(sql).params(args).query().listOfRows().stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"No se encontró el recurso."));
    }
    void require(boolean value) { if (!value) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Esta acción no corresponde a tu cuenta."); }
    List<Map<String,Object>> listings(String query, String campus, String category) {
        return db.sql("SELECT l.*, s.name AS seller_name FROM listings l JOIN students s ON s.id=l.seller_id WHERE l.status <> 'withdrawn' AND l.title ILIKE ? AND (? = '' OR l.campus = ?) AND (? = '' OR l.category = ?) ORDER BY l.created_at DESC LIMIT 100")
            .params("%"+query+"%",campus,campus,category,category).query().listOfRows();
    }
    @Transactional
    Map<String,Object> publish(UUID user, MarketController.ListingInput input) {
        if (!CAMPUSES.contains(input.campus()) || !CATEGORIES.contains(input.category()) || !List.of("Nuevo","Usado").contains(input.condition())) throw bad("Selecciona campus, categoría y condición válidos.");
        var image = row("SELECT * FROM images WHERE id=?", input.imageId());
        require(user.equals(image.get("owner_id")));
        var id = UUID.randomUUID();
        db.sql("INSERT INTO listings(id,seller_id,title,description,price,campus,category,condition,image_id) VALUES (?,?,?,?,?,?,?,?,?)")
            .params(id,user,input.title().strip(),input.description().strip(),input.price(),input.campus(),input.category(),input.condition(),input.imageId()).update();
        return row("SELECT * FROM listings WHERE id=?",id);
    }
    @Transactional
    Map<String,Object> contact(UUID user, UUID listingId) {
        var listing = row("SELECT * FROM listings WHERE id=? FOR UPDATE",listingId);
        if (user.equals(listing.get("seller_id"))) throw bad("No puedes comprar tu propio aviso.");
        if (!"available".equals(listing.get("status"))) throw conflict("El aviso ya no está disponible.");
        db.sql("INSERT INTO conversations(id,listing_id,buyer_id) VALUES (?,?,?) ON CONFLICT (listing_id,buyer_id) DO NOTHING")
            .params(UUID.randomUUID(),listingId,user).update();
        return row("SELECT * FROM conversations WHERE listing_id=? AND buyer_id=?",listingId,user);
    }
    Map<String,Object> conversation(UUID user, UUID id) {
        var c = row("SELECT c.*,l.seller_id,l.title,l.campus,l.price,l.status AS listing_status,s.name AS seller_name,b.name AS buyer_name FROM conversations c JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=l.seller_id JOIN students b ON b.id=c.buyer_id WHERE c.id=?",id);
        require(user.equals(c.get("buyer_id")) || user.equals(c.get("seller_id")));
        return c;
    }
    List<Map<String,Object>> conversations(UUID user) {
        return db.sql("SELECT c.*,l.title,s.name AS seller_name,b.name AS buyer_name FROM conversations c JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=l.seller_id JOIN students b ON b.id=c.buyer_id WHERE c.buyer_id=? OR l.seller_id=? ORDER BY l.created_at DESC LIMIT 100")
            .params(user,user).query().listOfRows();
    }
    Map<String,Object> detail(UUID user, UUID id) {
        var c = new HashMap<>(conversation(user,id));
        c.put("messages",db.sql("SELECT * FROM (SELECT * FROM messages WHERE conversation_id=? ORDER BY created_at DESC LIMIT 200) recent ORDER BY created_at")
            .param(id).query().listOfRows());
        var deal = db.sql("SELECT * FROM deals WHERE conversation_id=?").param(id).query().listOfRows().stream().findFirst();
        c.put("deal",deal.orElse(null));
        c.put("reviews",db.sql("SELECT r.* FROM reviews r JOIN deals d ON d.id=r.deal_id WHERE d.conversation_id=?").param(id).query().listOfRows());
        return c;
    }
    void message(UUID user, UUID id, String content) {
        conversation(user,id);
        db.sql("INSERT INTO messages(id,conversation_id,sender_id,content) VALUES (?,?,?,?)")
            .params(UUID.randomUUID(),id,user,content.strip()).update();
    }
    @Transactional
    Map<String,Object> propose(UUID user, UUID id, MarketController.DealInput input) {
        var c = conversation(user,id);
        var listing = row("SELECT * FROM listings WHERE id=? FOR UPDATE",c.get("listing_id"));
        if (!"available".equals(listing.get("status"))) throw conflict("El aviso ya no está disponible.");
        if (!input.campus().equals(c.get("campus"))) throw bad("El encuentro debe corresponder al campus del aviso.");
        if (!input.meetingAt().isAfter(OffsetDateTime.now())) throw bad("Elige una fecha futura.");
        if (db.sql("SELECT count(*) FROM deals WHERE conversation_id=?").param(id).query(Integer.class).single() > 0) throw conflict("Esta conversación ya tiene un acuerdo.");
        var deal = UUID.randomUUID();
        db.sql("INSERT INTO deals(id,conversation_id,price,campus,meeting_point,meeting_at,buyer_accepted,seller_accepted) VALUES (?,?,?,?,?,?,?,?)")
            .params(deal,id,input.price(),input.campus(),input.meetingPoint().strip(),input.meetingAt(),user.equals(c.get("buyer_id")),user.equals(c.get("seller_id"))).update();
        return detail(user,id);
    }
    @Transactional
    Map<String,Object> transition(UUID user, UUID conversationId, String action) {
        var c = conversation(user,conversationId);
        // Always lock the listing first: all competing deals serialize on the same product.
        var listing = row("SELECT * FROM listings WHERE id=? FOR UPDATE",c.get("listing_id"));
        var d = row("SELECT * FROM deals WHERE conversation_id=? FOR UPDATE",conversationId);
        var id = d.get("id"); var status = d.get("status");
        boolean buyer = user.equals(c.get("buyer_id"));
        if (action.equals("cancel")) {
            if ("completed".equals(status)) throw conflict("La entrega ya se completó.");
            db.sql("UPDATE deals SET status='cancelled' WHERE id=?").param(id).update();
            db.sql("UPDATE listings SET status='available',reserved_deal_id=NULL WHERE id=? AND reserved_deal_id=? AND status='reserved'").params(c.get("listing_id"),id).update();
        } else if (action.equals("accept")) {
            if (!"proposed".equals(status)) throw conflict("El acuerdo ya no espera aceptación.");
            if (!"available".equals(listing.get("status"))) throw conflict("Otra coordinación ya reservó el aviso.");
            var at = ((java.sql.Timestamp)d.get("meeting_at")).toInstant();
            if (at.isBefore(java.time.Instant.now())) throw conflict("La fecha del encuentro ya pasó. Cancela el acuerdo.");
            db.sql("UPDATE deals SET " + (buyer ? "buyer_accepted" : "seller_accepted") + "=true WHERE id=?").param(id).update();
            var both = db.sql("SELECT buyer_accepted AND seller_accepted FROM deals WHERE id=?").param(id).query(Boolean.class).single();
            if (both) {
                db.sql("UPDATE deals SET status='agreed' WHERE id=?").param(id).update();
                db.sql("UPDATE listings SET status='reserved',reserved_deal_id=? WHERE id=?").params(id,c.get("listing_id")).update();
            }
        } else if (action.equals("confirm")) {
            if (!"agreed".equals(status)) throw conflict("Primero ambos deben aceptar el encuentro.");
            require(id.equals(listing.get("reserved_deal_id")));
            db.sql("UPDATE deals SET " + (buyer ? "buyer_confirmed" : "seller_confirmed") + "=true WHERE id=?").param(id).update();
            var both = db.sql("SELECT buyer_confirmed AND seller_confirmed FROM deals WHERE id=?").param(id).query(Boolean.class).single();
            if (both) {
                db.sql("UPDATE deals SET status='completed' WHERE id=?").param(id).update();
                db.sql("UPDATE listings SET status='sold' WHERE id=?").param(c.get("listing_id")).update();
            }
        } else throw bad("Acción desconocida.");
        return detail(user,conversationId);
    }
    @Transactional
    void review(UUID user, UUID id, int rating, String comment) {
        conversation(user,id);
        var d = row("SELECT * FROM deals WHERE conversation_id=? FOR UPDATE",id);
        if (!"completed".equals(d.get("status"))) throw conflict("La reseña se habilita cuando ambos confirman la entrega.");
        var count = db.sql("SELECT count(*) FROM reviews WHERE deal_id=? AND reviewer_id=?").params(d.get("id"),user).query(Integer.class).single();
        if (count > 0) throw conflict("Ya dejaste una reseña para esta entrega.");
        db.sql("INSERT INTO reviews(id,deal_id,reviewer_id,rating,comment) VALUES (?,?,?,?,?)")
            .params(UUID.randomUUID(),d.get("id"),user,rating,comment.strip()).update();
    }
}
