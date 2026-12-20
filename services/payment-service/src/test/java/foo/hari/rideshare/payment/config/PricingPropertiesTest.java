package foo.hari.rideshare.payment.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Reads the real application.yml, with overrides in the form the Helm chart passes them. */
class PricingPropertiesTest {

    @EnableConfigurationProperties(PricingProperties.class)
    static class Config {}

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Config.class);

    @Test
    void everySettingHasADefault() {
        runner.run(context -> assertThat(context.getBean(PricingProperties.class))
                .usingRecursiveComparison().withComparatorForType(BigDecimal::compareTo, BigDecimal.class).isEqualTo(new PricingProperties(
                "CAD", new BigDecimal("3.00"), new BigDecimal("1.50"), new BigDecimal("1.0"), new BigDecimal("75"),
                List.of(new PricingProperties.Tax("HST", new BigDecimal("13"))))));
    }

    @Test
    void overridesReplaceOnlyWhatTheyName() {
        runner.withPropertyValues(
                "app.payment.ratePerKm=2",
                "app.payment.taxes[0].name=GST", "app.payment.taxes[0].ratePercent=5",
                "app.payment.taxes[1].name=QST", "app.payment.taxes[1].ratePercent=9.975")
            .run(context -> {
                PricingProperties pricing = context.getBean(PricingProperties.class);
                assertThat(pricing.ratePerKm()).isEqualByComparingTo(new BigDecimal("2"));
                assertThat(pricing.flatFare()).isEqualByComparingTo(new BigDecimal("3.00"));
                assertThat(pricing.taxes()).extracting(PricingProperties.Tax::name).containsExactly("GST", "QST");
            });
    }

    @Test
    void taxesCanBeTurnedOff() {
        runner.withPropertyValues("app.payment.taxes=")
            .run(context -> assertThat(context.getBean(PricingProperties.class).taxes()).isEmpty());
    }

    @Test
    void impossibleSettingsStopTheService() {
        runner.withPropertyValues("app.payment.flat-fare=-1").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("app.payment.driver-share-percent=101").run(context -> assertThat(context).hasFailed());
    }
}
