package com.tinride.ride;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The spec's fare rules (FareRules.DEFAULTS), checked against the worked example in docs/api/rides.md (5.2 km, 14 min). */
class FareCalculatorTest {

    private final FareRules rules = FareRules.DEFAULTS;

    @Test
    void matchesTheDocumentedExample() {
        assertThat(rules.fare(5.2, 14, Vehicle.CAR, false, true)).isEqualTo(1432);
        assertThat(rules.fare(5.2, 14, Vehicle.KEKE, false, true)).isEqualTo(1002);
        assertThat(rules.fare(5.2, 14, Vehicle.MOTORCYCLE, false, true)).isEqualTo(788);
    }

    @Test
    void normalDemandAndGoAndCome() {
        // 350 + 520 + 210 = 1080, + 2% = 1101.6
        assertThat(rules.fare(5.2, 14, Vehicle.CAR, false, false)).isEqualTo(1102);
        assertThat(rules.fare(5.2, 14, Vehicle.CAR, true, false)).isEqualTo(2203);
    }

    @Test
    void shortTripsCostAtLeastTheMinimum() {
        // 350 + 100 + 30 = 480 → 600, + 2% = 612; the vehicle factor still applies after the minimum
        assertThat(rules.fare(1, 2, Vehicle.CAR, false, false)).isEqualTo(612);
        assertThat(rules.fare(1, 2, Vehicle.KEKE, false, false)).isEqualTo(428);
    }

    @Test
    void waitingIsChargedPerWholeMinuteAndCommissionIs13Percent() {
        assertThat(FareRules.waitingFee(59, 25)).isZero();
        assertThat(FareRules.waitingFee(150, 25)).isEqualTo(50);
        assertThat(rules.commission(1432)).isEqualTo(186);
    }

    @Test
    void otherSettingsChangeTheFare() {
        // ₦120/km instead of ₦100: 350 + 624 + 210 = 1184, + 2% = 1207.68
        FareRules dearer = new FareRules(350, 120, 15, 600, 1.3, 1.0, 0.7, 0.55, 2.0, 2.0, 25, 13.0, 5_000);
        assertThat(dearer.fare(5.2, 14, Vehicle.CAR, false, false)).isEqualTo(1208);
    }
}
