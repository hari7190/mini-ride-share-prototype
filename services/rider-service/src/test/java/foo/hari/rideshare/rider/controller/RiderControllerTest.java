package foo.hari.rideshare.rider.controller;

import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import foo.hari.rideshare.rider.config.SecurityConfig;
import foo.hari.rideshare.rider.dto.RideRequestDTO;
import foo.hari.rideshare.rider.dto.RideStatusDTO;
import foo.hari.rideshare.rider.entity.Ride;
import foo.hari.rideshare.rider.entity.RideStatus;
import foo.hari.rideshare.rider.service.RiderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RiderController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "jwt.secret=test-only-secret-that-is-at-least-32-bytes")
class RiderControllerTest {

    private static final String RIDER_ID = "550e8400-e29b-41d4-a716-446655440001";
    private static final UUID DRIVER_ID = UUID.fromString("550e8400-e29b-41d4-a716-446655440009");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RiderService riderService;

    @Test
    void requestRide_returnsCreatedWithRideId() throws Exception {
        when(riderService.createRideRequest(any(RideRequestDTO.class), eq(RIDER_ID)))
                .thenReturn(Ride.builder().id(7L).build());

        mockMvc.perform(post("/api/rider/request")
                        .with(jwt().jwt(j -> j.subject(RIDER_ID)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pickupLocation\":\"-79.38,43.65\",\"destination\":\"-79.40,43.70\"}"))
                .andExpect(status().isCreated())
                .andExpect(content().string("7"));
    }

    @Test
    void getRideStatus_returnsOwnRide() throws Exception {
        when(riderService.getRideStatus(7L, RIDER_ID))
                .thenReturn(Optional.of(new RideStatusDTO(7L, RideStatus.ACCEPTED, DRIVER_ID, null)));

        mockMvc.perform(get("/api/rider/status/7").with(jwt().jwt(j -> j.subject(RIDER_ID))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rideId").value(7))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.driverId").value(DRIVER_ID.toString()));
    }

    @Test
    void getRideStatus_forUnknownOrForeignRide_isNotFound() throws Exception {
        when(riderService.getRideStatus(8L, RIDER_ID)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/rider/status/8").with(jwt().jwt(j -> j.subject(RIDER_ID))))
                .andExpect(status().isNotFound());
    }

    @Test
    void cancelRide_delegatesForTheCaller() throws Exception {
        mockMvc.perform(post("/api/rider/cancel/7").with(jwt().jwt(j -> j.subject(RIDER_ID))))
                .andExpect(status().isOk());
        verify(riderService).cancelRide(7L, RIDER_ID);
    }

    @Test
    void cancelRide_whenAlreadyCompleted_isConflict() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT)).when(riderService).cancelRide(7L, RIDER_ID);

        mockMvc.perform(post("/api/rider/cancel/7").with(jwt().jwt(j -> j.subject(RIDER_ID))))
                .andExpect(status().isConflict());
    }

    @Test
    void getRideStatus_withoutToken_isUnauthorized() throws Exception {
        mockMvc.perform(get("/api/rider/status/7")).andExpect(status().isUnauthorized());
    }
}
