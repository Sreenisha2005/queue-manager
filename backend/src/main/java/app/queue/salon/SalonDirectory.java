package app.queue.salon;

import app.queue.shared.TimeRange;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Read-only facts about a salon: who it is, what it offers, who can do what, and when they work.
 *
 * <p>Every lookup is limited to one salon. Anything missing, inactive where that matters, or
 * belonging to another salon throws {@link app.queue.shared.BusinessException} with
 * {@link app.queue.shared.ErrorCode#NOT_FOUND}, so a caller can't tell "not yours" from "not there".
 */
public interface SalonDirectory {

	Salon bySlug(String slug);

	Salon byOrg(UUID orgId);

	/** The services the salon offers today, by name. */
	List<ServiceOffering> services(UUID orgId);

	/** One offered service. */
	ServiceOffering service(UUID orgId, UUID serviceId);

	/** Active stylists who can perform the service, by name. */
	List<StaffMember> qualifiedStaff(UUID orgId, UUID serviceId);

	/**
	 * When the stylist can take customers on that day in the salon's time zone: where their
	 * shifts and the opening hours overlap, earliest first. Empty on a day off.
	 */
	List<TimeRange> workingTimes(UUID orgId, UUID staffId, LocalDate day);
}
