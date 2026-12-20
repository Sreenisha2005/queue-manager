package app.queue.scheduling;

import app.queue.shared.TimeRange;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The plan: reserved staff time. The only way any module changes it.
 *
 * <p>Every method joins the caller's transaction, or runs in its own if there is none. Two active
 * reservations for one stylist can never overlap; the database refuses it, so this holds however
 * many requests arrive at once. Writers for one stylist queue one after another rather than
 * deadlocking. A refused write leaves PostgreSQL's transaction unusable, so the caller must roll
 * back, not carry on. A deadlock is not translated: only the code that owns the transaction can
 * retry it.
 */
public interface StaffCalendar {

	/**
	 * Reserves time for one stylist and returns the new block's id.
	 *
	 * @param appointmentId the appointment, for kind {@link BlockKind#APPOINTMENT}; null for every other kind
	 * @throws app.queue.shared.BusinessException {@code SLOT_TAKEN} if the time overlaps an active
	 *     reservation; {@code NOT_FOUND} if the stylist is not in this salon
	 */
	UUID reserve(UUID orgId, UUID staffId, TimeRange during, BlockKind kind, UUID appointmentId);

	/**
	 * Moves a block to another time and stylist in one step. If the new place is taken, nothing changes.
	 *
	 * @throws app.queue.shared.BusinessException {@code SLOT_TAKEN}; {@code NOT_FOUND} if the block
	 *     is missing, released or in another salon, or the stylist is not in this salon
	 */
	void move(UUID orgId, UUID blockId, UUID newStaffId, TimeRange during);

	/**
	 * Frees a block's time.
	 *
	 * @throws app.queue.shared.BusinessException {@code NOT_FOUND} if the block is missing, already
	 *     released or in another salon
	 */
	void release(UUID orgId, UUID blockId);

	/**
	 * Active reservations that overlap the window, whole and sorted by start, with an entry (perhaps
	 * empty) for every requested stylist.
	 */
	Map<UUID, List<TimeRange>> reserved(UUID orgId, Collection<UUID> staffIds, TimeRange window);
}
