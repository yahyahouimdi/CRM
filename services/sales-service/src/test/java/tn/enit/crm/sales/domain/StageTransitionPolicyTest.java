package tn.enit.crm.sales.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class StageTransitionPolicyTest {

    @ParameterizedTest(name = "{0} -> {1} autorisé = {2}")
    @CsvSource({
        "NEW, QUALIFIED, true",
        "QUALIFIED, PROPOSAL, true",
        "PROPOSAL, NEGOTIATION, true",
        "NEGOTIATION, WON, true",
        "PROPOSAL, WON, true",
        "NEGOTIATION, QUALIFIED, true",
        "NEW, LOST, true",
        "NEW, WON, false",
        "QUALIFIED, WON, false",
        "WON, LOST, false",
        "LOST, NEW, false",
        "PROPOSAL, PROPOSAL, false"
    })
    void transitions(Stage from, Stage to, boolean allowed) {
        assertThat(StageTransitionPolicy.check(from, to) == null).isEqualTo(allowed);
    }
}
