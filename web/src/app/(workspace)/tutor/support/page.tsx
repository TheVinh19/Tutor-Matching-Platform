import { Suspense } from "react";
import { MyTickets } from "@/features/care/my-tickets";

export default function Page() {
  return <Suspense><MyTickets /></Suspense>;
}
