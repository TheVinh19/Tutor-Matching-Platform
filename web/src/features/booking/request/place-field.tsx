"use client";
import { useEffect, useState } from "react";
import { MapPin } from "lucide-react";
import { Button } from "@/components/ui/button";
import { fmtKm, placeName, whole, type Place } from "@/features/places/place";
import { PlaceDialog } from "@/features/places/place-dialog";
import { outOfReach, useReach } from "@/features/places/reach";
import { ADDRESSES } from "@/features/places/saved-addresses";
import { useStudyPlace } from "@/features/places/study-place";
import { api } from "@/lib/api";
import { cn } from "@/lib/utils";
import type { SavedAddress } from "@/types/api";

/**
 * Where to study in person. Only a place the tutor travels to gets in. The first one is filled in: where the old period is, what was chosen while
 * searching, or the learner's usual address, whichever comes first with a street.
 */
export function PlaceField({ tutorId, place, before, missing, choose, privacy = "Trước khi bạn thanh toán, gia sư chỉ thấy phường và khoảng cách. Địa chỉ đầy đủ hiện với gia sư sau khi chốt lịch." }: { tutorId: string; place: Place | null; before?: Place | null; missing: boolean; choose: (d: { place: Place | null }) => void; privacy?: string }) {
  const [open, setOpen] = useState(false);
  const [note, setNote] = useState<string | null>(null);
  const looked = useStudyPlace();
  const reach = useReach(tutorId, place);

  const empty = place === null;
  useEffect(() => {
    if (!empty) return;
    let gone = false;
    void (async () => {
      try {
        const usual = before ?? (looked && whole(looked) ? looked : (await api<SavedAddress[]>(ADDRESSES)).find((a) => a.isDefault)?.place);
        const refused = usual && await outOfReach(tutorId, usual);
        if (gone || !usual) return;
        if (refused) setNote(`${placeName(usual)}: ${refused}`);
        else choose({ place: usual });
      } catch { /* nothing filled in: it can still be chosen */ }
    })();
    return () => { gone = true; };
  }, [empty, before, looked, tutorId, choose]);

  return (
    <section aria-label="Địa điểm học" className={cn("grid gap-2 rounded-xl border p-4 text-sm", missing && !place && "border-destructive")}>
      <h3 className="font-semibold text-heading">Địa điểm học</h3>
      {place ? (
        <div className="flex gap-2">
          <MapPin className="mt-0.5 size-4 shrink-0 text-primary" aria-hidden />
          <div className="min-w-0">
            <p className="font-medium wrap-anywhere">{placeName(place)}</p>
            {place.detail && <p className="wrap-anywhere text-muted-foreground">{place.detail}</p>}
            {reach?.set && <p className={reach.within ? "text-success" : "text-warning"}>{fmtKm(reach.km!)} (đường thẳng), {reach.within ? "gia sư nhận dạy tới đó" : "ngoài phạm vi gia sư nhận dạy"}</p>}
          </div>
        </div>
      ) : note ? <p role="status" className="text-warning wrap-anywhere">{note}</p> : <p className="text-muted-foreground">Chọn nơi bạn muốn gia sư tới dạy.</p>}
      <Button variant="outline" className="w-fit" onClick={() => setOpen(true)}>{place ? "Đổi địa điểm" : "Chọn địa điểm học"}</Button>
      <p className="text-xs text-muted-foreground">{privacy}</p>
      <PlaceDialog title="Địa điểm học" open={open} onClose={() => setOpen(false)} need="address" saved start={place ?? looked} submit="Học tại đây"
        onPick={async (picked) => {
          const refused = await outOfReach(tutorId, picked);
          if (refused) throw new Error(refused);
          setNote(null);
          choose({ place: picked });
        }} />
    </section>
  );
}
