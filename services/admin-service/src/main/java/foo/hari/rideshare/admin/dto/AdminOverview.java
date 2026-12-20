package foo.hari.rideshare.admin.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Everything the admin dashboard shows. Lists are capped; the counts cover all rows. */
public record AdminOverview(
        Counts counts,
        List<DriverRow> drivers,
        List<RiderRow> riders,
        List<RideRow> rides,
        List<ActivityRow> activity
) {
    public record Counts(
            long driversOnline, long driversBusy, long driversOffline, long riders,
            long ridesWaiting, long ridesActive, long ridesCompleted, long ridesCancelled) {
    }

    /** The location and last seen time are null when the driver has stopped reporting. */
    public record DriverRow(
            UUID id, String name, String status, Long rideId, String rideStatus,
            Double longitude, Double latitude, OffsetDateTime lastSeenAt, long completedRides) {

        public DriverRow at(double longitude, double latitude, OffsetDateTime lastSeenAt) {
            return new DriverRow(id, name, status, rideId, rideStatus, longitude, latitude, lastSeenAt, completedRides);
        }
    }

    public record RiderRow(
            UUID id, String name, Long rideId, String rideStatus,
            long totalRides, long completedRides, long cancelledRides) {
    }

    public record RideRow(
            Long id, String status, String cancelReason, String rider, String driver,
            Double pickupLongitude, Double pickupLatitude,
            Double destinationLongitude, Double destinationLatitude,
            OffsetDateTime requestedAt, OffsetDateTime updatedAt) {
    }

    public record ActivityRow(
            Long id, OffsetDateTime occurredAt, String type, Long rideId, String rider, String driver) {
    }
}
