package foo.hari.rideshare.dispatch.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "ride_dispatch")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RideDispatch {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long tripId; // Link to the Rider Service's Trip

    private String riderId;
    
    private String driverId;

    /** Kept from the original request so a declined ride can be matched again. */
    private String pickupLocation;
    private String destination;

    /** Drivers who turned this ride down; they are not offered it again. */
    @Builder.Default
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "ride_dispatch_declines", joinColumns = @JoinColumn(name = "ride_dispatch_id"))
    @Column(name = "driver_id")
    private Set<String> declinedDriverIds = new HashSet<>();

    @Enumerated(EnumType.STRING)
    private DispatchStatus status; // SEARCHING, MATCHED, EXPIRED

    /** When the current search began; restarts if a driver declines. */
    private LocalDateTime searchStartedAt;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() { createdAt = LocalDateTime.now(); updatedAt = createdAt; }
    
    @PreUpdate
    protected void onUpdate() { updatedAt = LocalDateTime.now(); }
}
