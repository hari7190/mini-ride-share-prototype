package foo.hari.rideshare.locationtracker.service;

import foo.hari.rideshare.locationtracker.dto.DriverLocationDTO;
import foo.hari.rideshare.locationtracker.repository.DriverLocationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import java.util.UUID;

@ExtendWith(MockitoExtension.class)
class LocationTrackerServiceTest {

    private static final UUID DRIVER_ID =
            UUID.fromString("550e8400-e29b-41d4-a716-446655440009");

    @Mock
    private DriverLocationRepository driverLocationRepository;

    @InjectMocks
    private LocationTrackerService locationTrackerService;

    @Test
    void updateDriverLocation_savesDriverLocationWithCoordinates() {
        DriverLocationDTO dto = new DriverLocationDTO();
        dto.setCurrentLocation("-79.38,43.65");

        locationTrackerService.updateDriverLocation(DRIVER_ID.toString(), dto);

        verify(driverLocationRepository).save(eq(DRIVER_ID.toString()), eq(-79.38), eq(43.65), any(Instant.class));
    }

    @Test
    void updateDriverLocation_parsesCoordinatesWithSurroundingWhitespace() {
        DriverLocationDTO dto = new DriverLocationDTO();
        dto.setCurrentLocation(" -79.38 , 43.65 ");

        locationTrackerService.updateDriverLocation(DRIVER_ID.toString(), dto);

        verify(driverLocationRepository).save(eq(DRIVER_ID.toString()), eq(-79.38), eq(43.65), any(Instant.class));
    }

    @Test
    void updateDriverLocation_whenLocationFormatInvalid_throwsIllegalArgumentException() {
        DriverLocationDTO dto = new DriverLocationDTO();
        dto.setCurrentLocation("POINT (-79.38 43.65)");

        assertThrows(IllegalArgumentException.class,
                () -> locationTrackerService.updateDriverLocation(DRIVER_ID.toString(), dto));

        verify(driverLocationRepository, never()).save(any(), anyDouble(), anyDouble(), any());
    }
}
