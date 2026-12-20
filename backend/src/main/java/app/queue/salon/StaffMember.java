package app.queue.salon;

import java.util.UUID;

/** A stylist, by the name customers see. */
public record StaffMember(UUID id, String displayName) {
}
