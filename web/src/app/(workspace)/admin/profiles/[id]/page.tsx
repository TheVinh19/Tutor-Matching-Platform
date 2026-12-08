import { Suspense } from "react";
import { ProfileReviewDetail } from "@/features/admin/profile-review-detail";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <Suspense><ProfileReviewDetail id={(await params).id} /></Suspense>;
}
