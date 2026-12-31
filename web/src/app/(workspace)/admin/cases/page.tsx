import { CaseReview } from "@/features/admin/case-review";
import { StrikeProposals } from "@/features/admin/support-admin";

export default async function Page({ searchParams }: { searchParams: Promise<{ case?: string; tab?: string }> }) {
  const query = await searchParams;
  return (
    <>
      <CaseReview caseId={query.case} checks={query.tab === "checks"} />
      <StrikeProposals />
    </>
  );
}
