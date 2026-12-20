package foo.hari.rideshare.charging;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class ChargingServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(ChargingServiceApplication.class, args);
    }
}
