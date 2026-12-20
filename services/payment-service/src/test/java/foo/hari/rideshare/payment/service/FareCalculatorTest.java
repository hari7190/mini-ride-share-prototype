package foo.hari.rideshare.payment.service;

import foo.hari.rideshare.payment.config.PricingProperties;
import foo.hari.rideshare.payment.config.PricingProperties.Tax;
import foo.hari.rideshare.payment.entity.Payment.Breakdown;
import foo.hari.rideshare.payment.entity.Payment.TaxAmount;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FareCalculatorTest {

    private static final Tax HST = new Tax("HST", new BigDecimal("13"));

    @Test
    void calculatesFareTaxAndShares() {
        Breakdown breakdown = calculate("5.000", "1.0", "75", HST);

        assertEquals(new BigDecimal("3.00"), breakdown.flatFare());
        assertEquals(new BigDecimal("7.50"), breakdown.distanceFare());
        assertEquals(new BigDecimal("10.50"), breakdown.subtotal());
        assertEquals(List.of(new TaxAmount("HST", new BigDecimal("13"), new BigDecimal("1.37"))), breakdown.taxes());
        assertEquals(new BigDecimal("7.88"), breakdown.driverShare());
        assertEquals(new BigDecimal("2.62"), breakdown.platformShare());
        assertEquals(new BigDecimal("11.87"), FareCalculator.total(breakdown));
    }

    @Test
    void addsEveryTax() {
        Breakdown breakdown = calculate("5.000", "1.0", "75",
                new Tax("GST", new BigDecimal("5")), new Tax("QST", new BigDecimal("9.975")));
        assertEquals(new BigDecimal("0.53"), breakdown.taxes().get(0).amount());
        assertEquals(new BigDecimal("1.05"), breakdown.taxes().get(1).amount());
        assertEquals(new BigDecimal("12.08"), FareCalculator.total(breakdown));
    }

    @Test
    void worksWithoutTaxes() {
        assertEquals(new BigDecimal("10.50"), FareCalculator.total(calculate("5.000", "1.0", "75")));
    }

    @Test
    void distanceFactorOnlyChangesTheDistanceFare() {
        Breakdown breakdown = calculate("5.000", "1.3", "75", HST);
        assertEquals(new BigDecimal("3.00"), breakdown.flatFare());
        assertEquals(new BigDecimal("9.75"), breakdown.distanceFare());
    }

    @Test
    void sharesAlwaysAddUpToTheSubtotal() {
        for (int meters = 0; meters < 3000; meters += 7) {
            Breakdown breakdown = calculate(BigDecimal.valueOf(meters, 3).toString(), "1.0", "33.3", HST);
            assertEquals(breakdown.subtotal(), breakdown.driverShare().add(breakdown.platformShare()));
        }
    }

    private static Breakdown calculate(String km, String distanceFactor, String driverSharePercent, Tax... taxes) {
        return new FareCalculator(new PricingProperties("CAD", new BigDecimal("3.00"), new BigDecimal("1.50"),
                new BigDecimal(distanceFactor), new BigDecimal(driverSharePercent), List.of(taxes)))
                .calculate(new BigDecimal(km));
    }
}
