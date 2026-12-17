import { PayoutReview } from "@/features/admin/payout-review";

export default async function Page({ searchParams }: { searchParams: Promise<{ batch?: string }> }) {
  return <PayoutReview batch={(await searchParams).batch} />;
}
