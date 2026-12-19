package foo.hari.rideshare.dispatch;

import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@EnableScheduling
public class DispatchEngineApplication {

    public static void main(String[] args) {
        SpringApplication.run(DispatchEngineApplication.class, args);
    }
}
