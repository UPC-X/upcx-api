package pe.edu.upc.upcx.transactions.domain.model.valueobjects;

import pe.edu.upc.upcx.shared.domain.exceptions.DomainException;

/** What a participant does to a deal besides proposing or revising it. */
public enum DealAction {
    CANCEL("cancel"), ACCEPT("accept"), CONFIRM("confirm");

    private final String value;

    DealAction(String value) { this.value = value; }

    public static DealAction of(String value) {
        for (var action : values()) if (action.value.equals(value)) return action;
        throw DomainException.invalid("deal.action_unknown");
    }
}
