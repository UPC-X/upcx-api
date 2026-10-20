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
    static final List<String> CONDITIONS = List.of("Nuevo", "Como nuevo", "Usado");
    static final List<String> TYPES = List.of("product", "service", "tutoring");
    static final List<String> LANGUAGES = List.of("es", "en");
    // Quick picks only: they are not official meeting points.
    static final List<String> SUGGESTED_MEETING_POINTS = List.of("Entrada principal", "Biblioteca", "Cafetería");
    static final Map<String,String> SORTS = Map.of(
        "recent", "l.created_at DESC,l.id DESC",
        "price_asc", "l.price ASC,l.created_at DESC,l.id DESC",
        "price_desc", "l.price DESC,l.created_at DESC,l.id DESC");
    // Shared by the page query and its count, so X-Total-Count always matches the filters.
    static final String ACTIVE_LISTINGS = " FROM listings l JOIN students s ON s.id=l.seller_id WHERE l.status IN ('available','reserved')"
        + " AND (l.title ILIKE ? OR l.description ILIKE ?) AND (? = '' OR l.campus = ?) AND (? = '' OR l.category = ?)"
        + " AND (? = '' OR l.condition = ?) AND (? = '' OR l.type = ?)"
        + " AND (CAST(? AS numeric) IS NULL OR l.price >= CAST(? AS numeric)) AND (CAST(? AS numeric) IS NULL OR l.price <= CAST(? AS numeric))";
    Marketplace(JdbcClient db) { this.db = db; }
    Map<String,Object> row(String sql, Object... args) {
        return db.sql(sql).params(args).query().listOfRows().stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"No se encontró el recurso."));
    }
    void require(boolean value) { if (!value) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Esta acción no corresponde a tu cuenta."); }
    void page(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) throw bad("Usa un límite entre 1 y 100 y un desplazamiento no negativo.");
    }
    // Photos are attached in one query per response, so lists stay flat instead of issuing one query per listing.
    List<Map<String,Object>> withPhotos(List<Map<String,Object>> listings) {
        if (listings.isEmpty()) return listings;
        var ids = listings.stream().map(listing -> listing.get("id")).toList();
        var placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        var photos = db.sql("SELECT listing_id,image_id FROM listing_images WHERE listing_id IN ("+placeholders+") ORDER BY listing_id,position")
            .params(ids.toArray()).query().listOfRows();
        var byListing = new HashMap<Object,List<Object>>();
        for (var photo : photos) byListing.computeIfAbsent(photo.get("listing_id"), key -> new ArrayList<>()).add(photo.get("image_id"));
        for (var listing : listings) listing.put("image_ids", byListing.getOrDefault(listing.get("id"), List.of(listing.get("image_id"))));
        return listings;
    }
    Map<String,Object> withPhotos(Map<String,Object> listing) {
        withPhotos(new ArrayList<>(List.of(listing)));
        return listing;
    }
    record Search(List<Map<String,Object>> items, long total) {}
    Search search(String query, String campus, String category, String condition, String type, BigDecimal minPrice, BigDecimal maxPrice, String sort, int limit, int offset) {
        page(limit,offset);
        if (!SORTS.containsKey(sort)) throw bad("Ordena por recientes, precio ascendente o precio descendente.");
        if (!condition.isEmpty() && !CONDITIONS.contains(condition) || !type.isEmpty() && !TYPES.contains(type)) throw bad("Filtro de condición o tipo no válido.");
        if (minPrice != null && minPrice.signum() < 0 || maxPrice != null && maxPrice.signum() < 0) throw bad("El precio no puede ser negativo.");
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) throw bad("El precio mínimo no puede superar al máximo.");
        var term = "%"+query+"%";
        var filters = Arrays.asList(term,term,campus,campus,category,category,condition,condition,type,type,minPrice,minPrice,maxPrice,maxPrice);
        var total = db.sql("SELECT count(*)"+ACTIVE_LISTINGS).params(filters.toArray()).query(Long.class).single();
        var pageArgs = new ArrayList<Object>(filters); pageArgs.add(limit); pageArgs.add(offset);
        var items = db.sql("SELECT l.*,s.name AS seller_name"+ACTIVE_LISTINGS+" ORDER BY "+SORTS.get(sort)+" LIMIT ? OFFSET ?")
            .params(pageArgs.toArray()).query().listOfRows();
        return new Search(withPhotos(items),total);
    }
    Map<String,Object> listing(UUID user, UUID id) {
        return withPhotos(row("SELECT l.*,s.name AS seller_name FROM listings l JOIN students s ON s.id=l.seller_id WHERE l.id=? AND (l.status <> 'withdrawn' OR l.seller_id=?)",id,user));
    }
    List<Map<String,Object>> ownListings(UUID user, int limit, int offset) {
        page(limit,offset);
        return withPhotos(db.sql("SELECT l.*,s.name AS seller_name FROM listings l JOIN students s ON s.id=l.seller_id WHERE l.seller_id=? ORDER BY l.created_at DESC,l.id DESC LIMIT ? OFFSET ?")
            .params(user,limit,offset).query().listOfRows());
    }
    static String listingType(MarketController.ListingInput input) { return input.type() == null || input.type().isBlank() ? "product" : input.type().strip(); }
    static String listingCondition(MarketController.ListingInput input) { return blankToNull(input.condition()); }
    static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    static final int MAX_PHOTOS = 5;
    // imageId is the single-photo form kept for older clients; when both are sent, imageId must be the cover.
    static List<UUID> photos(MarketController.ListingInput input) {
        var ids = input.imageIds() == null || input.imageIds().isEmpty()
            ? (input.imageId() == null ? List.<UUID>of() : List.of(input.imageId())) : input.imageIds();
        if (ids.isEmpty() || ids.size() > MAX_PHOTOS || ids.stream().distinct().count() != ids.size()) throw bad("Usa entre 1 y 5 fotos distintas.");
        if (input.imageId() != null && !input.imageId().equals(ids.get(0))) throw bad("La portada debe ser la primera foto.");
        return ids;
    }
    List<UUID> validateListing(UUID user, MarketController.ListingInput input) {
        var type = listingType(input); var condition = listingCondition(input);
        if (!CAMPUSES.contains(input.campus()) || !CATEGORIES.contains(input.category()) || !TYPES.contains(type)) throw bad("Selecciona campus, categoría y tipo válidos.");
        if ("product".equals(type) && (condition == null || !CONDITIONS.contains(condition))) throw bad("Selecciona una condición válida para el producto.");
        if (!"product".equals(type) && condition != null) throw bad("Los servicios y las tutorías no llevan condición.");
        var photos = photos(input);
        for (var photo : photos) {
            var image = row("SELECT * FROM images WHERE id=?", photo);
            require(user.equals(image.get("owner_id")) && "listing".equals(image.get("purpose")));
        }
        return photos;
    }
    Map<String,Object> editableListing(UUID user, UUID id) {
        var listing = row("SELECT * FROM listings WHERE id=? FOR UPDATE",id);
        require(user.equals(listing.get("seller_id")));
        if (List.of("reserved","sold").contains(listing.get("status"))) throw conflict("No puedes modificar un aviso reservado o vendido.");
        var active = db.sql("SELECT count(*) FROM deals d JOIN conversations c ON c.id=d.conversation_id WHERE c.listing_id=? AND d.status IN ('proposed','agreed')")
            .param(id).query(Integer.class).single();
        if (active > 0) throw conflict("Cancela los acuerdos activos antes de modificar el aviso.");
        return listing;
    }
    @Transactional
    Map<String,Object> publish(UUID user, MarketController.ListingInput input) {
        var photos = validateListing(user,input);
        var id = UUID.randomUUID();
        db.sql("INSERT INTO listings(id,seller_id,title,description,price,campus,category,condition,image_id,type,continuous) VALUES (?,?,?,?,?,?,?,?,?,?,?)")
            .params(id,user,input.title().strip(),input.description().strip(),input.price(),input.campus(),input.category(),listingCondition(input),photos.get(0),listingType(input),Boolean.TRUE.equals(input.continuous())).update();
        savePhotos(id,photos);
        return withPhotos(row("SELECT * FROM listings WHERE id=?",id));
    }
    void savePhotos(UUID listing, List<UUID> photos) {
        for (int position = 0; position < photos.size(); position++) {
            db.sql("INSERT INTO listing_images(listing_id,image_id,position) VALUES (?,?,?)").params(listing,photos.get(position),position).update();
        }
    }
    @Transactional
    Map<String,Object> updateListing(UUID user, UUID id, MarketController.ListingInput input) {
        var listing = editableListing(user,id);
        if ("withdrawn".equals(listing.get("status"))) throw conflict("El aviso ya fue retirado.");
        var photos = validateListing(user,input);
        db.sql("UPDATE listings SET title=?,description=?,price=?,campus=?,category=?,condition=?,image_id=?,type=?,continuous=? WHERE id=?")
            .params(input.title().strip(),input.description().strip(),input.price(),input.campus(),input.category(),listingCondition(input),photos.get(0),listingType(input),Boolean.TRUE.equals(input.continuous()),id).update();
        db.sql("DELETE FROM listing_images WHERE listing_id=?").param(id).update();
        savePhotos(id,photos);
        return listing(user,id);
    }
    @Transactional
    Map<String,Object> withdrawListing(UUID user, UUID id) {
        editableListing(user,id);
        db.sql("UPDATE listings SET status='withdrawn' WHERE id=?").param(id).update();
        return listing(user,id);
    }
    // Sellers switch between available, paused and sold. Reservations and withdrawals are never set by hand.
    @Transactional
    Map<String,Object> changeStatus(UUID user, UUID id, String target) {
        if (!List.of("available","paused","sold").contains(target)) throw bad("Estado no válido: usa disponible, pausado o vendido.");
        var listing = editableListing(user,id);
        var current = (String) listing.get("status");
        if (target.equals(current)) return listing(user,id);
        if ("withdrawn".equals(current)) throw conflict("El aviso ya fue retirado.");
        var allowed = switch (target) {
            case "paused" -> "available".equals(current);
            case "available" -> "paused".equals(current);
            default -> List.of("available","paused").contains(current);
        };
        if (!allowed) throw conflict("Ese cambio de estado no está permitido para este aviso.");
        db.sql("UPDATE listings SET status=? WHERE id=?").params(target,id).update();
        return listing(user,id);
    }
    List<Map<String,Object>> favorites(UUID user, int limit, int offset) {
        page(limit,offset);
        return withPhotos(db.sql("SELECT l.*,s.name AS seller_name,f.created_at AS favorited_at FROM favorites f JOIN listings l ON l.id=f.listing_id JOIN students s ON s.id=l.seller_id WHERE f.student_id=? AND l.status <> 'withdrawn' ORDER BY f.created_at DESC,l.id DESC LIMIT ? OFFSET ?")
            .params(user,limit,offset).query().listOfRows());
    }
    // Completed deals only. Buyers see the seller as counterpart; sellers see the buyer.
    List<Map<String,Object>> history(UUID user, String role, int limit, int offset) {
        page(limit,offset);
        if (!List.of("buying","selling").contains(role)) throw bad("Elige compras (buying) o ventas (selling).");
        var buying = "buying".equals(role);
        var mine = buying ? "c.buyer_id" : "l.seller_id";
        var theirs = buying ? "l.seller_id" : "c.buyer_id";
        return db.sql("SELECT d.id AS deal_id,c.id AS conversation_id,l.id AS listing_id,l.title,d.price,d.campus,d.meeting_at,s.name AS counterpart_name,"
            + " EXISTS (SELECT 1 FROM reviews r WHERE r.deal_id=d.id AND r.reviewer_id=?) AS reviewed"
            + " FROM deals d JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id="+theirs
            + " WHERE d.status='completed' AND "+mine+"=? ORDER BY d.meeting_at DESC,d.id DESC LIMIT ? OFFSET ?")
            .params(user,user,limit,offset).query().listOfRows();
    }
    @Transactional
    Map<String,Object> favorite(UUID user, UUID id) {
        var listing = row("SELECT * FROM listings WHERE id=? FOR UPDATE",id);
        if ("withdrawn".equals(listing.get("status"))) throw conflict("El aviso ya fue retirado.");
        db.sql("INSERT INTO favorites(student_id,listing_id) VALUES (?,?) ON CONFLICT DO NOTHING").params(user,id).update();
        return listing(user,id);
    }
    void unfavorite(UUID user, UUID id) {
        db.sql("DELETE FROM favorites WHERE student_id=? AND listing_id=?").params(user,id).update();
    }
    Map<String,Object> studentProfile(UUID id, int limit, int offset) {
        page(limit,offset);
        var profile = new LinkedHashMap<>(row("SELECT id,name,campus,career,cycle FROM students WHERE id=? AND verified",id));
        profile.put("sales_count",db.sql("SELECT count(*) FROM deals d JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id WHERE d.status='completed' AND l.seller_id=?").param(id).query(Long.class).single());
        String received = " FROM reviews r JOIN deals d ON d.id=r.deal_id JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id WHERE d.status='completed' AND (CASE WHEN r.reviewer_id=c.buyer_id THEN l.seller_id ELSE c.buyer_id END)=?";
        profile.putAll(row("SELECT coalesce(round(avg(r.rating),2),0) AS rating,count(*) AS review_count"+received,id));
        var breakdown = new LinkedHashMap<String,Object>();
        for (int stars = 1; stars <= 5; stars++) breakdown.put(String.valueOf(stars), 0L);
        db.sql("SELECT r.rating,count(*) AS total"+received+" GROUP BY r.rating").param(id).query().listOfRows()
            .forEach(count -> breakdown.put(String.valueOf(count.get("rating")), count.get("total")));
        profile.put("rating_breakdown", breakdown);
        profile.put("reviews",db.sql("SELECT r.id,r.reviewer_id,r.rating,r.comment,r.created_at,s.name AS reviewer_name FROM reviews r JOIN students s ON s.id=r.reviewer_id JOIN deals d ON d.id=r.deal_id JOIN conversations c ON c.id=d.conversation_id JOIN listings l ON l.id=c.listing_id WHERE d.status='completed' AND (CASE WHEN r.reviewer_id=c.buyer_id THEN l.seller_id ELSE c.buyer_id END)=? ORDER BY r.created_at DESC,r.id DESC LIMIT ? OFFSET ?")
            .params(id,limit,offset).query().listOfRows());
        return profile;
    }
    Map<String,Object> meta() {
        var points = new LinkedHashMap<String,Object>();
        for (var campus : CAMPUSES) points.put(campus, SUGGESTED_MEETING_POINTS);
        var meta = new LinkedHashMap<String,Object>();
        meta.put("campuses", CAMPUSES); meta.put("categories", CATEGORIES); meta.put("conditions", CONDITIONS);
        meta.put("types", TYPES); meta.put("suggested_meeting_points", points);
        return meta;
    }
    @Transactional
    Map<String,Object> updateProfile(UUID user, MarketController.ProfileInput input) {
        var campus = blankToNull(input.campus());
        if (campus != null && !CAMPUSES.contains(campus)) throw bad("Selecciona un campus válido.");
        db.sql("UPDATE students SET name=?,campus=?,career=?,cycle=?,language=?,payment_phone=? WHERE id=?")
            .params(input.name().strip(),campus,blankToNull(input.career()),blankToNull(input.cycle()),input.language(),blankToNull(input.paymentPhone()),user).update();
        return row("SELECT id,email,name,campus,career,cycle,language,payment_phone FROM students WHERE id=?",user);
    }
    void activity(UUID id) {
        db.sql("UPDATE conversations SET last_activity_at=clock_timestamp() WHERE id=?").param(id).update();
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
        return conversations(user,100,0);
    }
    List<Map<String,Object>> conversations(UUID user, int limit, int offset) {
        page(limit,offset);
        return db.sql("SELECT c.*,l.title,s.name AS seller_name,b.name AS buyer_name,"
            + " (SELECT m.content FROM messages m WHERE m.conversation_id=c.id ORDER BY m.created_at DESC,m.id DESC LIMIT 1) AS last_message,"
            + " (SELECT max(m.created_at) FROM messages m WHERE m.conversation_id=c.id) AS last_message_at,"
            + " (SELECT count(*) FROM messages m WHERE m.conversation_id=c.id AND m.sender_id<>?"
            + "   AND m.created_at > coalesce((SELECT r.read_at FROM conversation_reads r WHERE r.conversation_id=c.id AND r.student_id=?),'-infinity')) AS unread_count"
            + " FROM conversations c JOIN listings l ON l.id=c.listing_id JOIN students s ON s.id=l.seller_id JOIN students b ON b.id=c.buyer_id"
            + " WHERE c.buyer_id=? OR l.seller_id=? ORDER BY c.last_activity_at DESC,c.id DESC LIMIT ? OFFSET ?")
            .params(user,user,user,user,limit,offset).query().listOfRows();
    }
    @Transactional
    void markRead(UUID user, UUID id) {
        conversation(user,id);
        db.sql("INSERT INTO conversation_reads(conversation_id,student_id,read_at) VALUES (?,?,clock_timestamp()) ON CONFLICT (conversation_id,student_id) DO UPDATE SET read_at=excluded.read_at")
            .params(id,user).update();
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
    @Transactional
    void message(UUID user, UUID id, String content) {
        conversation(user,id);
        db.sql("INSERT INTO messages(id,conversation_id,sender_id,content) VALUES (?,?,?,?)")
            .params(UUID.randomUUID(),id,user,content.strip()).update();
        activity(id);
    }
    @Transactional
    Map<String,Object> propose(UUID user, UUID id, MarketController.DealInput input) {
        var c = conversation(user,id);
        var listing = row("SELECT * FROM listings WHERE id=? FOR UPDATE",c.get("listing_id"));
        if (!"available".equals(listing.get("status"))) throw conflict("El aviso ya no está disponible.");
        validateDeal(input,listing);
        if (db.sql("SELECT count(*) FROM deals WHERE conversation_id=?").param(id).query(Integer.class).single() > 0) throw conflict("Esta conversación ya tiene un acuerdo.");
        var deal = UUID.randomUUID();
        db.sql("INSERT INTO deals(id,conversation_id,price,campus,meeting_point,meeting_at,buyer_accepted,seller_accepted,proposer_id) VALUES (?,?,?,?,?,?,?,?,?)")
            .params(deal,id,input.price(),input.campus(),input.meetingPoint().strip(),input.meetingAt(),user.equals(c.get("buyer_id")),user.equals(c.get("seller_id")),user).update();
        activity(id);
        return detail(user,id);
    }
    void validateDeal(MarketController.DealInput input, Map<String,Object> listing) {
        if (!input.campus().equals(listing.get("campus"))) throw bad("El encuentro debe corresponder al campus del aviso.");
        if (!input.meetingAt().isAfter(OffsetDateTime.now())) throw bad("Elige una fecha futura.");
    }
    @Transactional
    Map<String,Object> updateDeal(UUID user, UUID conversationId, MarketController.DealInput input) {
        var c = conversation(user,conversationId);
        // Match transitions: lock the listing before its deal, including while releasing a reservation.
        var listing = row("SELECT * FROM listings WHERE id=? FOR UPDATE",c.get("listing_id"));
        var d = row("SELECT * FROM deals WHERE conversation_id=? FOR UPDATE",conversationId);
        var id = d.get("id");
        if (!List.of("proposed","agreed").contains(d.get("status"))) throw conflict("No puedes modificar un acuerdo completado o cancelado.");
        if (Boolean.TRUE.equals(d.get("buyer_confirmed")) || Boolean.TRUE.equals(d.get("seller_confirmed"))) throw conflict("Ya se confirmó una entrega. Completa la confirmación o cancela el acuerdo antes de continuar.");
        boolean ownReservation = "reserved".equals(listing.get("status")) && id.equals(listing.get("reserved_deal_id"));
        if (!"available".equals(listing.get("status")) && !ownReservation) throw conflict("Otra coordinación ya reservó el aviso o dejó de estar disponible.");
        validateDeal(input,listing);
        boolean buyer = user.equals(c.get("buyer_id"));
        // A revision is accepted only by its editor; the counterpart must accept the new terms.
        db.sql("UPDATE deals SET price=?,campus=?,meeting_point=?,meeting_at=?,status='proposed',buyer_accepted=?,seller_accepted=?,buyer_confirmed=false,seller_confirmed=false WHERE id=?")
            .params(input.price(),input.campus(),input.meetingPoint().strip(),input.meetingAt(),buyer,!buyer,id).update();
        db.sql("UPDATE listings SET status='available',reserved_deal_id=NULL WHERE id=? AND reserved_deal_id=? AND status='reserved'")
            .params(c.get("listing_id"),id).update();
        activity(conversationId);
        return detail(user,conversationId);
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
        activity(conversationId);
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
        activity(id);
    }
}
