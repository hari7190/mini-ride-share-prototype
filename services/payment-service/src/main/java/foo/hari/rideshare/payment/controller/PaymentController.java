package foo.hari.rideshare.payment.controller;

import foo.hari.rideshare.payment.entity.Payment;
import foo.hari.rideshare.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/payment")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    /** Also answers 404 for other people's rides, so that it does not reveal which ones exist. */
    @GetMapping("/{rideId}")
    public ResponseEntity<Payment> payment(@AuthenticationPrincipal Jwt jwt, @PathVariable("rideId") Long rideId) {
        return ResponseEntity.of(paymentService.findForUser(rideId, UUID.fromString(jwt.getSubject())));
    }
}
