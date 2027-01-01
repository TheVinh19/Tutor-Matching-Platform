"use client";
import Link from "next/link";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { ErrorBox, useAction } from "@/components/common";
import { CLOSED_PLAN, MODE_LABEL, STARTED_PLAN } from "@/config/labels";
import { useLoad } from "@/hooks/use-load";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import type { Me, PlanContact, PlanDetail, PlanLearner } from "@/types/api";
import { PlaceText } from "./session-place";
import type { Role } from "./session-state";

/** Why a request led to no period, and what can be done instead. */
export function Ended({ detail: { plan }, role }: { detail: PlanDetail; role: Role }) {
  const text = plan.status === "REJECTED" ? "Gia sư đã từ chối yêu cầu này."
    : plan.status === "EXPIRED" ? (plan.proposedAt ? "Đã hết hạn giữ lịch mà chưa thanh toán. Lịch đã được trả lại." : "Yêu cầu đã hết hạn.") : "Yêu cầu này đã hủy.";
  return (
    <div className="grid gap-2 rounded-xl border bg-muted/60 p-4 text-sm">
      <p className="font-medium">{text}</p>
      {plan.rejectReason && <p>Lý do: {plan.rejectReason}</p>}
      {role === "LEARNER" && <Link href={`/tutors/${plan.tutorId}`} className="max-md:tap w-fit text-primary hover:underline">Xem lịch của gia sư để đặt lại</Link>}
    </div>
  );
}

/** learner: what the one who studies wants, for the tutor only. */
export function PlanInfo({ detail: { plan, places }, learner, role, base, children }: { detail: PlanDetail; learner?: PlanLearner | null; role: Role; base: string; children?: React.ReactNode }) {
  const place = places.find((p) => p.id === plan.placeId);
  const deciding = role === "TUTOR" && plan.status === "REQUESTED";
  const rows: [string, React.ReactNode][] = [["Hình thức", MODE_LABEL[plan.mode]]];
  if (place) rows.push(["Địa điểm", <PlaceText key="p" place={place} />]);
  else if (plan.mode === "OFFLINE") rows.push(["Địa điểm", <span key="p" className="text-warning">Chưa có</span>]);
  if (learner?.goal) rows.push(["Mục tiêu", learner.goal]);
  if (learner?.area) rows.push(["Khu vực", learner.area]);
  if (plan.note) rows.push(["Lời nhắn", plan.note]);
  if (plan.status === "PROPOSED" && plan.holdExpiresAt) rows.push(["Giữ lịch đến", <span key="h" className="font-medium text-primary">{fmtDateTime(plan.holdExpiresAt)}</span>]);
  if (plan.paymentStatus === "PAID_HELD") rows.push(["Thanh toán", STARTED_PLAN.includes(plan.status) && !CLOSED_PLAN.includes(plan.status) ? "Đã nhận, Lumi đang giữ tiền" : "Đã nhận"]);
  if (plan.paymentStatus === "PAYMENT_PENDING_MOCK") rows.push(["Thanh toán", <span key="m" className="text-muted-foreground">Dữ liệu mẫu, không qua cổng</span>]);
  if (plan.renewedFrom) {
    rows.push(["Gia hạn từ", <span key="r"><Link className="text-primary hover:underline" href={`${base}/plans/${plan.renewedFrom}`}>kỳ trước</Link>
      {plan.renewalQualifiedAt && <span className="text-muted-foreground"> · gia hạn hợp lệ</span>}</span>]);
  }
  if (plan.closedAt) rows.push(["Kết thúc", fmtDate(plan.closedAt)]);
  return (
    <Card>
      <CardHeader><CardTitle><h2>Thông tin</h2></CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <dl className="grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-1.5">
          {rows.map(([name, value]) => <div key={name} className="contents"><dt className="text-muted-foreground">{name}</dt><dd className="break-words">{value}</dd></div>)}
        </dl>
        {deciding && place?.within === false && <p className="font-medium text-warning">Địa điểm này nằm ngoài phạm vi dạy bạn đang khai. Hãy cân nhắc trước khi nhận.</p>}
        {deciding && place && !place.address && <p className="text-muted-foreground">Địa chỉ đầy đủ hiện sau khi học viên thanh toán.</p>}
        {children}
        {plan.status === "HET_KY_CON_NGHIA_VU" && <p className="text-destructive">Còn buổi tạm khóa, chờ xếp bù hoặc đang có vụ việc; kỳ chưa đóng.</p>}
      </CardContent>
    </Card>
  );
}

/** KN01: no in-app chat; the parties call or text each other once the plan is confirmed. */
export function ContactCard({ planId, role }: { planId: string; role: Role }) {
  const { data: contact, error, reload } = useLoad<PlanContact>(`/v1/bookings/plans/${planId}/contact`);
  const { data: me, reload: reloadMe } = useLoad<Me>("/v1/identity/me");
  const [phone, setPhone] = useState("");
  const save = useAction();
  const other = role === "TUTOR" ? contact?.learnerPhone : contact?.tutorPhone;

  return (
    <Card>
      <CardHeader><CardTitle>Liên hệ</CardTitle></CardHeader>
      <CardContent className="grid gap-3 text-sm">
        <ErrorBox error={error} />
        {contact && (
          <p>
            <span className="font-medium">{role === "TUTOR" ? "SĐT người thuê" : "SĐT gia sư"}:</span>{" "}
            {other ? <a className="text-primary hover:underline" href={`tel:${other}`}>{other}</a> : <span className="text-muted-foreground">chưa cập nhật</span>}
          </p>
        )}
        {me && !me.phone && (
          <form className="grid gap-1.5" onSubmit={(e) => {
            e.preventDefault();
            void save.run(async () => { await api("/v1/identity/me/phone", { method: "PUT", body: { phone } }); await Promise.all([reloadMe(), reload()]); });
          }}>
            <Label htmlFor="my-phone">SĐT của bạn (để bên kia liên hệ)</Label>
            <div className="flex gap-2">
              <Input id="my-phone" inputMode="tel" required pattern="0[0-9]{9}" title="10 chữ số, bắt đầu bằng 0" value={phone} onChange={(e) => setPhone(e.target.value)} />
              <Button type="submit" disabled={save.pending}>Lưu</Button>
            </div>
            <ErrorBox error={save.error} />
          </form>
        )}
        <p className="text-muted-foreground">Nếu có khiếu nại, hãy lưu lại ảnh chụp tin nhắn trao đổi để làm bằng chứng.</p>
      </CardContent>
    </Card>
  );
}
