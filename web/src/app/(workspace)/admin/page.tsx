import { Suspense } from "react";
import { ProfileReview } from "@/features/admin/profile-review";

export default function Page() {
  return <Suspense><ProfileReview /></Suspense>;
}
