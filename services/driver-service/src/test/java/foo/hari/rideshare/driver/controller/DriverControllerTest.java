package foo.hari.rideshare.driver.controller;

import foo.hari.rideshare.driver.config.SecurityConfig;
import foo.hari.rideshare.driver.dto.RideDTO;
import foo.hari.rideshare.driver.entity.RideStatus;
import foo.hari.rideshare.driver.service.DriverService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigInteger;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Goes through the Spring context so the controller must use the managed DriverService bean. */
@WebMvcTest(DriverController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "jwt.secret=test-only-secret-that-is-at-least-32-bytes")
class DriverControllerTest {

    private static final String DRIVER_ID = "550e8400-e29b-41d4-a716-446655440009";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DriverService driverService;

    @Test
    void fetchRides_usesInjectedService() throws Exception {
        when(driverService.fetchRide(DRIVER_ID))
                .thenReturn(Optional.of(new RideDTO(BigInteger.valueOf(42), RideStatus.MATCHED)));

        mockMvc.perform(get("/api/driver/ride-request").with(jwt().jwt(j -> j.subject(DRIVER_ID))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rideId").value(42))
                .andExpect(jsonPath("$.status").value("MATCHED"));
    }

    @Test
    void fetchRides_whenNoRide_isNoContent() throws Exception {
        when(driverService.fetchRide(DRIVER_ID)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/driver/ride-request").with(jwt().jwt(j -> j.subject(DRIVER_ID))))
                .andExpect(status().isNoContent());
    }

    @Test
    void fetchRides_withoutToken_isUnauthorized() throws Exception {
        mockMvc.perform(get("/api/driver/ride-request")).andExpect(status().isUnauthorized());
    }
}
