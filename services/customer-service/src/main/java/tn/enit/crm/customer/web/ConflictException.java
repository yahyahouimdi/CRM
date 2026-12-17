package tn.enit.crm.customer.web;

/** Conflit avec l'état existant (doublon, transition interdite) : 409 Problem Details. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
