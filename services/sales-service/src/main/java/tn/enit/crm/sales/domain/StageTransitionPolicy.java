package tn.enit.crm.sales.domain;

/**
 * Règles de changement d'étape (logique métier pure, testée unitairement) :
 * <ul>
 *   <li>une opportunité close (GAGNÉ/PERDU) ne change plus d'étape ;</li>
 *   <li>on ne peut pas « changer » vers l'étape courante ;</li>
 *   <li>GAGNÉ n'est possible qu'après une proposition (PROPOSITION ou NÉGOCIATION) ;</li>
 *   <li>PERDU est possible depuis toute étape ouverte ;</li>
 *   <li>entre étapes ouvertes, avancer ou reculer est autorisé (requalification).</li>
 * </ul>
 */
public final class StageTransitionPolicy {

    private StageTransitionPolicy() {
    }

    /** @return null si la transition est permise, sinon le motif du refus. */
    public static String check(Stage from, Stage to) {
        if (to == null) {
            return "L'étape cible est obligatoire";
        }
        if (from.isClosed()) {
            return "L'opportunité est close (" + from + ") : son étape ne peut plus changer";
        }
        if (from == to) {
            return "L'opportunité est déjà à l'étape " + to;
        }
        if (to == Stage.WON && from != Stage.PROPOSAL && from != Stage.NEGOTIATION) {
            return "Une opportunité ne peut être gagnée qu'après l'étape PROPOSAL ou NEGOTIATION";
        }
        return null;
    }
}
