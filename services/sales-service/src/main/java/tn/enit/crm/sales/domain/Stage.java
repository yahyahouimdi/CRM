package tn.enit.crm.sales.domain;

/**
 * Étapes du pipeline : NOUVEAU → QUALIFIÉ → PROPOSITION → NÉGOCIATION → GAGNÉ / PERDU.
 * GAGNÉ et PERDU sont terminales.
 */
public enum Stage {
    NEW, QUALIFIED, PROPOSAL, NEGOTIATION, WON, LOST;

    public boolean isClosed() {
        return this == WON || this == LOST;
    }
}
