"use client";
import { useState } from "react";
import { Button } from "@/components/ui/button";
import type { Place } from "@/features/places/place";
import { PlaceDialog } from "@/features/places/place-dialog";
import { setStudyPlace } from "@/features/places/study-place";

/** Opens the map to say where to study, while looking for a tutor. */
export function StudyPlaceButton({ place, primary, onPicked }: { place: Place | null; primary?: boolean; onPicked?: () => void }) {
  const [open, setOpen] = useState(false);
  return (
    <>
      <Button variant={primary ? "default" : "outline"} onClick={() => setOpen(true)}>{place ? "Đổi địa điểm" : "Chọn địa điểm học"}</Button>
      <PlaceDialog title="Địa điểm học" open={open} onClose={() => setOpen(false)} need="pin" saved start={place} submit="Tìm quanh đây"
        onPick={(picked) => { setStudyPlace(picked); onPicked?.(); }} />
    </>
  );
}
