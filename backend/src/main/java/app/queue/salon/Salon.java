package app.queue.salon;

import java.time.ZoneId;
import java.util.UUID;

/** A salon as customers see it: its public slug, its one branch's time zone and its currency. */
public record Salon(UUID orgId, UUID branchId, String slug, String name, ZoneId zone, String currency) {
}
