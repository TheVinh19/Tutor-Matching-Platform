import { TopUpPayment } from "@/features/payments/top-up-payment";

export default async function Page({ params }: { params: Promise<{ changeId: string }> }) {
  return <TopUpPayment id={(await params).changeId} />;
}
