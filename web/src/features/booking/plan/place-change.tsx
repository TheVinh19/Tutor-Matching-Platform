"use client";
import { useState } from "react";
import { ErrorBox, ReasonAction, useAction } from "@/components/common";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { placeName, type Place } from "@/features/places/place";
import { PlaceDialog } from "@/features/places/place-dialog";
import { useReach } from "@/features/places/reach";
import { api, fmtDate, fmtDateTime } from "@/lib/api";
import { isoToday } from "@/lib/week";
import type { PlaceChange, PlanDetail, StudyPlace } from "@/types/api";
import { PlaceText } from "./session-place";
import type { Role } from "./session-state";
import { TravelNote, useTravel } from "./travel";

/** MAP04: the learner's open request to study somewhere else, with what this side can do about it. */
export function OpenPlaceChange({ change, place, role, onDone }: { change: PlaceChange; place?: StudyPlace; role: Role; onDone: () => void }) {
  const { pending, error, run } = useAction();
  const act = (path: string, body?: unknown) => run(async () => { await api(`/v1/bookings/place-changes/${change.id}/${path}`, { method: "POST", body }); onDone(); });
  const travel = useTravel(role === "TUTOR" ? `/v1/bookings/plans/${change.planId}/travel` : null, "{}");
  return (
    <div className="grid gap-2 text-sm">
      <p className="font-medium">{role === "LEARNER" ? "Bạn" : "Học viên"} đề nghị đổi địa điểm học từ {fmtDate(change.effectiveFrom)}</p>
      {place && <PlaceText place={place} />}
      {role === "TUTOR" && place?.within === false && <p className="font-medium text-warning">Nơi này nằm ngoài phạm vi dạy bạn đã khai. Bạn vẫn có thể đồng ý.</p>}
      <p className="text-muted-foreground">Hạn trả lời: {fmtDateTime(change.expiresAt)}. Quá hạn thì học ở nơi cũ. Học phí không đổi.</p>
      <TravelNote legs={travel} />
      <ErrorBox error={error} />
      <div className="flex flex-wrap gap-2">
        {role === "LEARNER" ? <Button size="sm" variant="outline" disabled={pending} onClick={() => act("cancel")}>Hủy đề nghị</Button> : (
          <>
            <Button size="sm" disabled={pending} onClick={() => act("accept")}>Đồng ý đổi</Button>
            <ReasonAction label="Từ chối" variant="destructive" placeholder="Lý do từ chối" onSubmit={(reason) => act("decline", { reason })} />
          </>
        )}
      </div>
    </div>
  );
}

/** Asks the tutor to teach somewhere else from a date on, or adds the place of a period agreed before places were kept. */
export function PlaceChangeForm({ detail: { plan, places }, onDone, onClose }: { detail: PlanDetail; onDone: () => void; onClose: () => void }) {
  const [place, setPlace] = useState<Place | null>(null);
  const [from, setFrom] = useState(isoToday());
  const [choosing, setChoosing] = useState(false);
  const { pending, error, run } = useAction();
  const reach = useReach(plan.tutorId, place);
  const now = places.find((p) => p.id === plan.placeId)?.address;
  return (
    <form className="grid gap-4 text-sm" onSubmit={(e) => {
      e.preventDefault();
      if (place) void run(async () => { await api(`/v1/bookings/plans/${plan.id}/place-changes`, { method: "POST", body: { place, effectiveFrom: from } }); onDone(); });
    }}>
      {now && <p><span className="text-muted-foreground">Đang học tại:</span> {placeName(now)}</p>}
      <div className="grid gap-2">
        <span className="font-medium">Địa điểm mới</span>
        {place && <p className="wrap-anywhere">{placeName(place)}</p>}
        {reach?.within === false && <p className="text-warning">Nơi này nằm ngoài phạm vi gia sư nhận dạy, gia sư có thể từ chối.</p>}
        <Button variant="outline" className="w-fit" onClick={() => setChoosing(true)}>{place ? "Chọn nơi khác" : "Chọn địa điểm"}</Button>
      </div>
      <div className="grid gap-1.5">
        <Label htmlFor="pc-from">Áp dụng từ ngày</Label>
        <Input id="pc-from" type="date" required min={isoToday()} max={plan.endDate && plan.endDate >= isoToday() ? plan.endDate : undefined} value={from} onChange={(e) => setFrom(e.target.value)} />
      </div>
      <ErrorBox error={error} />
      <div className="flex gap-2">
        <Button type="submit" disabled={pending || !place}>{pending ? "Đang gửi…" : "Gửi đề nghị"}</Button>
        <Button variant="ghost" onClick={onClose}>Đóng</Button>
      </div>
      <p className="text-xs text-muted-foreground">Gia sư trả lời trong 24 giờ hoặc trước buổi đầu tiên bị ảnh hưởng. Buổi đang chờ xếp bù cũng chuyển sang nơi mới, buổi đã học thì giữ nguyên.</p>
      <PlaceDialog title="Địa điểm học mới" open={choosing} onClose={() => setChoosing(false)} need="address" saved start={place ?? now ?? null} onPick={setPlace} />
    </form>
  );
}
