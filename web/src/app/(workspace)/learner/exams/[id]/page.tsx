import { TakeExam } from "@/features/assessment/take-exam";

export default async function Page({ params, searchParams }: { params: Promise<{ id: string }>; searchParams: Promise<{ plan?: string }> }) {
  return <TakeExam id={(await params).id} planId={(await searchParams).plan} />;
}
