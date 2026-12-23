import { useRef, useState } from "react";
import { View } from "react-native";

import { LinkButton, Notice, Txt } from "@/components/ui";
import {
  ApiError,
  createBooking,
  getSalon,
  getSlots,
  type Booking,
  type BookingInput,
  type Salon,
  type Service,
  type Stylist,
} from "@/lib/api";
import { formatPrice } from "@/lib/money";
import { newRequestKey } from "@/lib/requestKey";
import { clocksDiffer, deviceTimeZone, formatDate, formatTime, salonDay, salonToday, zoneCity } from "@/lib/time";
import { theme } from "@/theme";

import { Confirmation } from "./Confirmation";
import { DetailsForm, type Details } from "./DetailsForm";
import { Page } from "./Page";
import { ServicePicker } from "./ServicePicker";
import { SlotPicker } from "./SlotPicker";
import { StaffPicker } from "./StaffPicker";
import { Steps } from "./Steps";
import { useLoaded } from "./useLoaded";

const { color, size, space } = theme;

const STEPS = ["service", "stylist", "time", "details"] as const;
type Step = (typeof STEPS)[number];

const TITLES: Record<Step, string> = {
  service: "Choose a service",
  stylist: "Choose a stylist",
  time: "Choose a time",
  details: "Your details",
};
const NO_DETAILS: Details = { name: "", email: "", phone: "" };

/** The chosen time is no longer possible: choose again from fresh times. */
const TIME_IS_GONE: Record<string, string> = {
  SLOT_TAKEN: "That time was just taken. Here's what's still free.",
  TOO_SOON: "That time is now too soon to book. Here's what's still free.",
  TOO_FAR: "That time can't be booked any more. Here's what's still free.",
  OUTSIDE_HOURS: "That time can't be booked any more. Here's what's still free.",
  INVALID_START: "That time can't be booked any more. Here's what's still free.",
};

/** The service or stylist itself has gone since the page was opened. */
const SALON_CHANGED = ["NOT_FOUND", "STAFF_NOT_QUALIFIED"];

/** Everything else keeps the visitor at their details, with what to do next. */
const REFUSED: Record<string, string> = {
  INVALID_INPUT: "Please check your details and try again.",
  RATE_LIMITED: "Too many booking attempts from your connection. Please try again in an hour, or contact the salon.",
  TRY_AGAIN: "The salon is busy right now. Please try again.",
  KEY_REUSED:
    "Your booking already went through with the details you sent first. To change them, please contact the salon.",
  NETWORK: "We couldn't reach the salon. Check your connection and press Book again. You won't be booked twice.",
};
const UNEXPECTED = "Something went wrong on our side. Please try again.";

const codeOf = (error: unknown) => (error instanceof ApiError ? error.code : "INTERNAL");

/** The public booking page: finds the salon, then hands over to the four steps. */
export function BookingPage({ slug }: { slug: string }) {
  const [attempt, setAttempt] = useState(0);
  const [changed, setChanged] = useState(false);
  const salon = useLoaded(`${slug} ${attempt}`, () => getSalon(slug));
  const reload = () => setAttempt(attempt + 1);

  if (salon.data) {
    return (
      <BookVisit
        salon={salon.data}
        changed={changed}
        onSalonChanged={() => {
          setChanged(true);
          reload();
        }}
      />
    );
  }
  return (
    <View style={{ flex: 1, backgroundColor: color.page }}>
      <View style={{ maxWidth: size.paneMax, paddingHorizontal: space.lg, paddingVertical: space.xl }}>
        {salon.error === undefined ? (
          <Txt role="status" tone="inkSoft">
            Opening the appointment book…
          </Txt>
        ) : codeOf(salon.error) === "NOT_FOUND" ? (
          <Notice message="We can't find this salon." detail="Check the link, or ask the salon for a new one." />
        ) : (
          <LoadFailed onRetry={reload} />
        )}
      </View>
    </View>
  );
}

function LoadFailed({ onRetry }: { onRetry: () => void }) {
  return (
    <>
      <Notice message="We couldn't reach the salon." detail="Check your connection and try again." />
      <LinkButton title="Try again" onPress={onRetry} />
    </>
  );
}

type BookVisitProps = { salon: Salon; changed: boolean; onSalonChanged: () => void };

function BookVisit({ salon, changed, onSalonChanged }: BookVisitProps) {
  const { slug, timeZone, currency } = salon;
  const [step, setStep] = useState<Step>("service");
  const [service, setService] = useState<Service>();
  const [stylist, setStylist] = useState<Stylist | null>(null);
  const [day, setDay] = useState(() => salonToday(timeZone, new Date()));
  const [start, setStart] = useState<string>();
  const [details, setDetails] = useState(NO_DETAILS);
  const [booking, setBooking] = useState<Booking>();

  /** Why the visitor is back at the times, and which time it was about. */
  const [gone, setGone] = useState<{ code: string; start: string }>();
  const [failure, setFailure] = useState<{ message?: string; fields: Record<string, string> }>();
  const [busy, setBusy] = useState(false);
  const sending = useRef(false);
  /** One key per chosen visit, so sending it again can never book it twice. */
  const request = useRef({ visit: "", key: "" });

  const chosen = service && { serviceId: service.id, ...(stylist && { staffId: stylist.id }) };

  // Free times go stale, so every visit to the time step asks again.
  const [timesOpened, setTimesOpened] = useState(0);
  const slots = useLoaded(
    step === "time" && chosen ? [chosen.serviceId, chosen.staffId, day, timesOpened].join(" ") : null,
    async () => (chosen ? (await getSlots(slug, { ...chosen, day })).map((slot) => slot.start) : []),
  );

  const go = (next: Step) => {
    if (next === "time") setTimesOpened(timesOpened + 1);
    setFailure(undefined);
    setStep(next);
  };

  const chooseService = (picked: Service) => {
    setService(picked);
    setGone(undefined);
    go("stylist");
  };
  const chooseStylist = (picked: Stylist | null) => {
    setStylist(picked);
    setGone(undefined);
    go("time");
  };
  const chooseTime = (picked: string) => {
    const visit = [service?.id, stylist?.id, picked].join(" ");
    if (request.current.visit !== visit) request.current = { visit, key: newRequestKey() };
    setStart(picked);
    setGone(undefined);
    go("details");
  };

  const refused = (error: unknown, wanted: string) => {
    const code = codeOf(error);
    if (code in TIME_IS_GONE) {
      setGone({ code, start: wanted });
      go("time");
    } else if (SALON_CHANGED.includes(code)) {
      onSalonChanged();
    } else {
      const { name, email, phone } = (error instanceof ApiError && error.fields) || {};
      const fields = Object.fromEntries(Object.entries({ name, email, phone }).filter(([, reason]) => reason));
      const message = Object.keys(fields).length ? undefined : (REFUSED[code] ?? UNEXPECTED);
      setFailure({ message, fields });
    }
  };

  const book = async (input: BookingInput) => {
    // A ref, because a second click can arrive before the disabled button is drawn.
    if (sending.current) return;
    sending.current = true;
    setBusy(true);
    setFailure(undefined);
    await createBooking(slug, input, request.current.key).then(setBooking, (error) => refused(error, input.start));
    sending.current = false;
    setBusy(false);
  };

  const startAgain = () => {
    request.current = { visit: "", key: "" };
    setBooking(undefined);
    setDetails(NO_DETAILS);
    setDay(salonToday(timeZone, new Date()));
    go("service");
  };

  if (booking) {
    return (
      <Page salon={salon.name} status="Booked" focusOn={booking.id}>
        <TimeZoneNote timeZone={timeZone} at={booking.start} />
        <Confirmation booking={booking} timeZone={timeZone} onAgain={startAgain} />
      </Page>
    );
  }

  const rows = [
    { step: "service", label: "Service", value: service ? `${service.name}, ${service.durationMinutes} min` : "" },
    { step: "stylist", label: "Stylist", value: stylist?.name ?? "Anyone" },
    {
      step: "time",
      label: "Time",
      value: start ? `${formatDate(salonDay(start, timeZone), "short")}, ${formatTime(start, timeZone)}` : "",
    },
    { step: "details", label: "You", value: "" },
  ];
  // The API lists services nobody offers yet; booking one could only be refused.
  const offered = salon.services.filter((offering) => offering.staff.length > 0);

  return (
    <Page
      salon={salon.name}
      status="Book a visit"
      title={TITLES[step]}
      focusOn={`${step} ${timesOpened}`}
      steps={(wide) => (
        <Steps rows={rows} current={STEPS.indexOf(step)} wide={wide} onChange={(i) => go(STEPS[i])} />
      )}
    >
      {step === "service" && (
        <>
          {changed && <Notice message="The salon has changed its services. Please choose again." />}
          {offered.length === 0 && <Txt>This salon isn&apos;t taking bookings online yet.</Txt>}
          <ServicePicker services={offered} currency={currency} onChoose={chooseService} />
        </>
      )}
      {step === "stylist" && service && <StaffPicker stylists={service.staff} onChoose={chooseStylist} />}
      {step === "time" && (
        <>
          {gone && <Notice message={TIME_IS_GONE[gone.code]} detail="We've kept your details." />}
          <TimeZoneNote timeZone={timeZone} at={`${day}T12:00:00Z`} />
          {slots.error === undefined ? (
            <SlotPicker
              timeZone={timeZone}
              today={salonToday(timeZone, new Date())}
              day={day}
              onDay={(picked) => {
                setDay(picked);
                setGone(undefined);
              }}
              slots={slots.data ?? null}
              taken={gone?.code === "SLOT_TAKEN" ? gone.start : undefined}
              stylistChosen={stylist !== null}
              onChoose={chooseTime}
              onAnyone={() => chooseStylist(null)}
            />
          ) : (
            <LoadFailed onRetry={() => go("time")} />
          )}
        </>
      )}
      {step === "details" && service && chosen && start && (
        <>
          {failure?.message && <Notice message={failure.message} />}
          <TimeZoneNote timeZone={timeZone} at={start} />
          <DetailsForm
            details={details}
            onChange={setDetails}
            errors={failure?.fields ?? {}}
            submitLabel={`Book ${formatTime(start, timeZone)} with ${stylist?.name ?? "anyone"}, ${formatPrice(service.priceMinor, currency)}`}
            busy={busy}
            onSubmit={() =>
              book({
                ...chosen,
                start,
                name: details.name,
                ...(details.email && { email: details.email }),
                ...(details.phone && { phone: details.phone }),
              })
            }
          />
        </>
      )}
    </Page>
  );
}

/** Only for visitors whose own clock differs from the salon's at that moment. */
function TimeZoneNote({ timeZone, at }: { timeZone: string; at: string }) {
  if (!clocksDiffer(timeZone, deviceTimeZone(), new Date(at))) return null;
  return (
    <Txt tone="inkSoft" style={{ marginBottom: space.md }}>
      Times are in the salon&apos;s time zone ({zoneCity(timeZone)}).
    </Txt>
  );
}
