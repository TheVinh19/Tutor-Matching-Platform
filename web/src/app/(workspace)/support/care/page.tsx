import { Suspense } from "react";
import { CareBoard } from "@/features/care/care-board";

export default function Page() {
  return <Suspense><CareBoard /></Suspense>;
}
