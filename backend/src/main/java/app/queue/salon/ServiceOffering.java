package app.queue.salon;

import java.time.Duration;
import java.util.UUID;

/**
 * A service a salon offers. The buffer is clean-up time after the service, reserved with it.
 * The price is in whole minor units of the salon's currency (paise for INR).
 */
public record ServiceOffering(UUID id, String name, Duration duration, Duration buffer, long priceMinor) {
}
