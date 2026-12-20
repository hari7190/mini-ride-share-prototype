package foo.hari.rideshare.payment.dto;

/** What a payment needs to know about a ride. The distance is the straight line in km. */
public record CompletedRide(
    Long rideId,
    String riderId,
    String riderName,
    String driverId,
    String driverName,
    double pickupLongitude,
    double pickupLatitude,
    double destinationLongitude,
    double destinationLatitude,
    double distanceKm
) {}
