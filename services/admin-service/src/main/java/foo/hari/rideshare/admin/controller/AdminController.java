package foo.hari.rideshare.admin.controller;

import foo.hari.rideshare.admin.dto.AdminOverview;
import foo.hari.rideshare.admin.repository.AdminQueryRepository;
import foo.hari.rideshare.admin.repository.DriverLocationRepository;
import foo.hari.rideshare.admin.repository.RidePaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Read-only view of the whole platform for the admin dashboard. */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private static final int MAX_ROWS = 100;

    private final AdminQueryRepository queries;
    private final DriverLocationRepository driverLocations;
    private final RidePaymentRepository ridePayments;

    /**
     * Runs before every endpoint in this class. Tokens do not carry a role, and looking it up each
     * time means that removing someone's admin role takes effect at once.
     */
    @ModelAttribute
    void requireAdmin(@AuthenticationPrincipal Jwt jwt) {
        if (!queries.isAdmin(UUID.fromString(jwt.getSubject()))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Admin account required");
        }
    }

    @GetMapping("/overview")
    public AdminOverview overview() {
        return new AdminOverview(
                queries.counts(),
                driverLocations.addTo(queries.drivers(MAX_ROWS)),
                queries.riders(MAX_ROWS),
                ridePayments.addTo(queries.rides(MAX_ROWS)),
                queries.activity(MAX_ROWS));
    }

    /** Full history of one ride, newest first. */
    @GetMapping("/rides/{id}/activity")
    public List<AdminOverview.ActivityRow> rideActivity(@PathVariable("id") Long id) {
        return queries.rideActivity(id);
    }
}
