import { SupportCases } from "@/features/care/support-cases";

export default async function Page({ searchParams }: { searchParams: Promise<{ case?: string }> }) {
  return <SupportCases caseId={(await searchParams).case} />;
}
