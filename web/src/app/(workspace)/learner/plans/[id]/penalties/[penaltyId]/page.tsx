import { PenaltyPayment } from "@/features/payments/penalty-payment";

export default async function Page({ params }: { params: Promise<{ penaltyId: string }> }) {
  return <PenaltyPayment id={(await params).penaltyId} />;
}
