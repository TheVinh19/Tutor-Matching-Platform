"use client";
import { MapPin, Navigation } from "lucide-react";
import { buttonVariants } from "@/components/ui/button";
import { fmtKm, placeName } from "@/features/places/place";
import { useLoad } from "@/hooks/use-load";
import type { PlanDetail, Session, StudyPlace } from "@/types/api";

/** A place of a period as this person may see it: the whole address, or only the ward and how far it is. */
export function PlaceText({ place: { address, ward, province, km } }: { place: Pick<StudyPlace, "address" | "ward" | "province" | "km"> }) {
  return (
    <div className="grid gap-1">
      <p className="wrap-anywhere">{address ? placeName(address) : `${ward}, ${province}`}</p>
      {address?.detail && <p className="wrap-anywhere text-muted-foreground">{address.detail}</p>}
      {km !== null && <p className="text-muted-foreground">{fmtKm(km)} (đường thẳng) từ nơi gia sư dạy</p>}
      {address && (
        <a href={`https://www.google.com/maps/dir/?api=1&destination=${address.lat},${address.lng}`} target="_blank" rel="noreferrer" className={buttonVariants({ variant: "outline", size: "sm", className: "mt-1 w-fit" })}>
          <Navigation aria-hidden /> Chỉ đường
        </a>
      )}
    </div>
  );
}

/** Where one lesson in person is. A session only names its place; the period has what this person may read of it. */
export function SessionPlace({ session }: { session: Session }) {
  if (!session.placeId) return <p className="text-warning">Kỳ học chưa có địa điểm.</p>;
  return <PlaceOf key={session.placeId} id={session.placeId} planId={session.planId} />; // moved while the page is open: asked anew
}

function PlaceOf({ id, planId }: { id: string; planId: string }) {
  const { data, error } = useLoad<PlanDetail>(`/v1/bookings/plans/${planId}`);
  const place = data?.places.find((p) => p.id === id);
  if (place) return <PlaceText place={place} />;
  return <p className="text-muted-foreground">{error || data ? "Chưa tải được địa điểm học." : "Đang tải địa điểm học…"}</p>;
}

export const PlaceIcon = () => <MapPin className="mt-0.5 size-4 shrink-0 text-muted-foreground" aria-hidden />;
