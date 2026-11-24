package pe.edu.upc.upcx.analytics.domain.model.valueobjects;

import java.util.List;

/** Experiments running now. Only one per topic, so nobody is exposed to two that touch the same screen. */
public final class Experiments {
    /** EX02 (US53): how the listing detail invites the buyer to start the conversation inside UPC-X. */
    public static final String CONTACT = "ex02_contacto";
    public static final List<String> ACTIVE = List.of(CONTACT);

    private Experiments() {}
}
