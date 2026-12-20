package foo.hari.rideshare.payment.service;

import foo.hari.rideshare.payment.config.PricingProperties;
import foo.hari.rideshare.payment.entity.Payment.Breakdown;
import foo.hari.rideshare.payment.entity.Payment.TaxAmount;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Every amount is rounded to cents, and the parts always add up to the totals. */
@Component
@RequiredArgsConstructor
public class FareCalculator {

    private final PricingProperties pricing;

    public Breakdown calculate(BigDecimal distanceKm) {
        BigDecimal flatFare = cents(pricing.flatFare());
        BigDecimal distanceFare = cents(distanceKm.multiply(pricing.distanceFactor()).multiply(pricing.ratePerKm()));
        BigDecimal subtotal = flatFare.add(distanceFare);
        List<TaxAmount> taxes = pricing.taxes().stream()
                .map(tax -> new TaxAmount(tax.name(), tax.ratePercent(), percentOf(subtotal, tax.ratePercent())))
                .toList();
        BigDecimal driverShare = percentOf(subtotal, pricing.driverSharePercent());
        return new Breakdown(flatFare, distanceFare, subtotal, taxes, driverShare, subtotal.subtract(driverShare));
    }

    public static BigDecimal total(Breakdown breakdown) {
        return breakdown.taxes().stream().map(TaxAmount::amount).reduce(breakdown.subtotal(), BigDecimal::add);
    }

    private static BigDecimal percentOf(BigDecimal amount, BigDecimal percent) {
        return cents(amount.multiply(percent).movePointLeft(2));
    }

    private static BigDecimal cents(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
