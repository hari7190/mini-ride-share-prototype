package foo.hari.rideshare.admin.config;

import org.springframework.boot.autoconfigure.mongo.MongoClientSettingsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

/** The driver waits 30 seconds for MongoDB by default, which would stall the whole dashboard. */
@Configuration
public class MongoConfig {

    private static final int TIMEOUT_SECONDS = 2;

    @Bean
    public MongoClientSettingsBuilderCustomizer shortMongoTimeouts() {
        return settings -> settings
                .applyToClusterSettings(cluster -> cluster.serverSelectionTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS))
                .applyToSocketSettings(socket -> socket
                        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS));
    }
}
