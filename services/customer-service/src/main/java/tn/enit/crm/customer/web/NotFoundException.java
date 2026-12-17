package tn.enit.crm.customer.web;

/** Ressource introuvable : traduite en 404 Problem Details. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
