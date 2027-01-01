"use client";
import { useEffect, useEffectEvent, useState } from "react";
import { CircleCheck } from "lucide-react";
import { Modal } from "@/components/modal";
import { Button } from "@/components/ui/button";
import { PROVIDER_LABEL } from "@/config/labels";
import { api, fmtDateTime, fmtMoney } from "@/lib/api";
import type { Charge } from "@/types/api";

/**
 * Back from VNPAY: its answer stands in the address, signed like its IPN. Hands it to payment-service, which checks the signature and counts each
 * payment once, so the result shows even when the IPN is late or cannot reach this server. VNPAY shows no result page of its own, so a payment
 * Lumi has recorded is announced here, once. onDone: reads the invoice again.
 */
export function VnpayReturn({ charge, onDone }: { charge: Charge; onDone: () => unknown }) {
  const [back, setBack] = useState(false);
  const done = useEffectEvent(onDone);
  useEffect(() => {
    const answer = new URLSearchParams(window.location.search);
    if (!answer.has("vnp_SecureHash")) return;
    api<{ RspCode: string }>(`/v1/payments/webhooks/vnpay?${answer}`).then(({ RspCode }) => {
      if (RspCode === "00" || RspCode === "02") {
        window.history.replaceState(window.history.state, "", window.location.pathname);
        setBack(answer.get("vnp_ResponseCode") === "00");
      }
      void done();
    }, () => { /* the address keeps the answer, so a reload sends it again */ });
  }, []);
  const close = () => setBack(false);
  return (
    <Modal title="Thanh toán thành công" open={back && charge.status === "PAID"} onClose={close}>
      <div className="grid gap-4 text-sm">
        <div className="grid justify-items-center gap-2 text-center">
          <CircleCheck className="size-14 text-success" aria-hidden />
          <p className="text-2xl font-bold text-heading tabular-nums">{fmtMoney(charge.paidAmount)}</p>
          <p className="text-muted-foreground">Lumi đã nhận được tiền của bạn.</p>
        </div>
        <dl className="grid grid-cols-[110px_minmax(0,1fr)] gap-x-2 gap-y-1.5 rounded-lg bg-muted/60 p-3">
          <dt className="text-muted-foreground">Hóa đơn</dt><dd className="font-mono wrap-anywhere">{charge.code}</dd>
          <dt className="text-muted-foreground">Cách trả</dt><dd>{PROVIDER_LABEL[charge.provider]}</dd>
          <dt className="text-muted-foreground">Lúc trả</dt><dd>{fmtDateTime(charge.paidAt)}</dd>
          <dt className="text-muted-foreground">Mã giao dịch</dt><dd className="font-mono wrap-anywhere">{charge.providerTxn}</dd>
        </dl>
        <Button size="lg" onClick={close}>Xem chi tiết</Button>
      </div>
    </Modal>
  );
}
