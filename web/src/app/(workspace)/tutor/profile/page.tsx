import { Suspense } from "react";
import { redirect } from "next/navigation";
import { movedProfile } from "@/features/tutors/profile-parts";
import { TutorProfilePage } from "@/features/tutors/tutor-profile";

/** Links from before the profile was split into two pages, in old notifications and bookmarks, still lead to the right place. */
export default async function Page({ searchParams }: { searchParams: Promise<Record<string, string | string[] | undefined>> }) {
  const { tab, muc } = await searchParams;
  const moved = movedProfile([tab].flat()[0], [muc].flat()[0]);
  if (moved) redirect(moved);
  return <Suspense><TutorProfilePage /></Suspense>;
}
