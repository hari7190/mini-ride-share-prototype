package foo.hari.rideshare.rider.controller;

import foo.hari.rideshare.rider.dto.RideStatusDTO;
import foo.hari.rideshare.rider.dto.RideRequestDTO;
import foo.hari.rideshare.rider.entity.Ride;
import foo.hari.rideshare.rider.service.RiderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/rider")
public class RiderController {

    @Autowired
    private RiderService riderService;

    /**
     * POST /api/rider/request
     * The @AuthenticationPrincipal Jwt jwt ensures that only valid tokens get here.
     */
    @PostMapping("/request")
    public ResponseEntity<?> requestRide(
            @RequestBody RideRequestDTO rideRequestDTO,
            @AuthenticationPrincipal Jwt jwt) {

        try {
            // 1. Extract the unique User ID (Subject) from the JWT
            // This 'sub' claim was set by your Auth Service during login
            String riderId = jwt.getSubject();

            // 2. Optional: Extract other claims if your Auth Service provides them
            // String email = jwt.getClaim("email");

            // 3. Delegate business logic to the service
            Ride savedTrip = riderService.createRideRequest(rideRequestDTO, riderId);

            // 4. Return the saved trip with a 201 Created status
            return new ResponseEntity<>(savedTrip.getId(), HttpStatus.CREATED);

        } catch (Exception e) {
            // Basic error handling for your prototype
            return ResponseEntity
                    .status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", "Could not process ride request", "message", e.getMessage()));
        }
    }

    /**
     * GET /api/rider/status/{id}
     * Status of one of the caller's own rides; 404 for anyone else's.
     */
    @GetMapping("/status/{id}")
    public ResponseEntity<RideStatusDTO> getRideStatus(@PathVariable("id") Long id, @AuthenticationPrincipal Jwt jwt) {
        return riderService.getRideStatus(id, jwt.getSubject())
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * POST /api/rider/cancel/{id}
     * Cancels one of the caller's own rides; 409 once it is completed or already cancelled.
     */
    @PostMapping("/cancel/{id}")
    public ResponseEntity<String> cancelRide(@PathVariable("id") Long id, @AuthenticationPrincipal Jwt jwt) {
        riderService.cancelRide(id, jwt.getSubject());
        return ResponseEntity.ok("ride-cancelled");
    }
}
