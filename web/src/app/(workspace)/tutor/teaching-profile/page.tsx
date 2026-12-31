import { Suspense } from "react";
import { ProfileEditor } from "@/features/tutors/profile-editor";

export default function Page() {
  return <Suspense><ProfileEditor /></Suspense>;
}
