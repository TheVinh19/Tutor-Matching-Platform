import { PaymentStatus } from "@/features/payments/plan-payment";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <PaymentStatus planId={(await params).id} />;
}
