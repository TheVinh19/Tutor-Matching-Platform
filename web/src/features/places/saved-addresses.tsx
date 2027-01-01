"use client";
import { MapPin } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useKnownMe } from "@/features/identity/use-me";
import type { Place } from "@/features/places/place";
import { useLoad } from "@/hooks/use-load";
import type { SavedAddress } from "@/types/api";

export const ADDRESSES = "/v1/identity/me/addresses";

/** The learner's own addresses to choose from. Nothing for anyone else, without any, or when they cannot be loaded: the map still works. */
export function SavedAddresses({ onPick }: { onPick: (place: Place) => void }) {
  const learner = useKnownMe()?.role === "LEARNER";
  const { data } = useLoad<SavedAddress[]>(learner ? ADDRESSES : null);
  if (!data?.length) return null;
  return (
    <div className="grid gap-1.5">
      <p className="font-medium">Địa chỉ đã lưu</p>
      <div className="flex flex-wrap gap-2">
        {data.map(({ id, name, place }) => (
          <Button key={id} variant="outline" size="sm" className="h-auto min-h-9 max-w-full whitespace-normal py-1.5 text-left" onClick={() => onPick(place)}>
            <MapPin aria-hidden /><span className="min-w-0 wrap-anywhere">{name} · <span className="font-normal">{place.line}</span></span>
          </Button>
        ))}
      </div>
    </div>
  );
}
