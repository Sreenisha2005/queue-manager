import { useLocalSearchParams } from "expo-router";
import Head from "expo-router/head";

import { BookingPage } from "@/components/booking/BookingPage";

/** The salon's public link, /s/glow. Customers use it in a browser; the app never leads here. */
export default function SalonBooking() {
  const { slug } = useLocalSearchParams<{ slug: string }>();
  return (
    <>
      <Head>
        <title>Book a visit</title>
      </Head>
      <BookingPage key={slug} slug={slug} />
    </>
  );
}
