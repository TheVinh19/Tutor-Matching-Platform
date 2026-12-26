import { Suspense } from "react";
import { SupportCenter } from "@/features/care/support-center";

export default function Page() {
  return <Suspense><SupportCenter role="LEARNER" /></Suspense>;
}
