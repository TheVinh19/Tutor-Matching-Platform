import { CaseReview } from "@/features/admin/case-review";
import { StrikeProposals } from "@/features/admin/support-admin";

export default async function Page({ searchParams }: { searchParams: Promise<{ case?: string }> }) {
  return (
    <>
      <CaseReview caseId={(await searchParams).case} />
      <StrikeProposals />
    </>
  );
}
