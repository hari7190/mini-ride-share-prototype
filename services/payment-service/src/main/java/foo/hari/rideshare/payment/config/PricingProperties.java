package foo.hari.rideshare.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.util.List;

/**
 * How rides are priced. The defaults are in application.yml.
 *
 * @param distanceFactor     multiplies the straight-line distance
 * @param driverSharePercent the driver's part of the fare before tax
 */
@ConfigurationProperties("app.payment")
public record PricingProperties(
        String currency,
        BigDecimal flatFare,
        BigDecimal ratePerKm,
        BigDecimal distanceFactor,
        BigDecimal driverSharePercent,
        List<Tax> taxes
) {
    public record Tax(String name, BigDecimal ratePercent) {
        public Tax {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("app.payment.taxes: every tax needs a name");
            }
            requireNotNegative("taxes." + name + ".rate-percent", ratePercent);
        }
    }

    public PricingProperties {
        if (currency == null || currency.isBlank()) {
            throw new IllegalArgumentException("app.payment.currency must be set");
        }
        requireNotNegative("flat-fare", flatFare);
        requireNotNegative("rate-per-km", ratePerKm);
        requireNotNegative("distance-factor", distanceFactor);
        requireNotNegative("driver-share-percent", driverSharePercent);
        if (driverSharePercent.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new IllegalArgumentException("app.payment.driver-share-percent must not be above 100");
        }
        taxes = taxes == null ? List.of() : List.copyOf(taxes);
    }

    private static void requireNotNegative(String name, BigDecimal value) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException("app.payment." + name + " must be 0 or more, but is " + value);
        }
    }
}
