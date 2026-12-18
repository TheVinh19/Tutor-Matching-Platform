import { InvoiceDetailView } from "@/features/admin/invoice-detail";

export default async function Page({ params }: { params: Promise<{ id: string }> }) {
  return <InvoiceDetailView id={(await params).id} />;
}
