"use client";
import { useLoad } from "@/hooks/use-load";
import { api } from "@/lib/api";
import { fmtKm, type Point } from "./place";

/** From a tutor to a place, as tutor-service rounds it. set: the tutor said how far they go; else the rest is null. */
type Reach = { set: boolean; within: boolean | null; km: number | null };

// By POST: where somebody lives must not be in a URL.
const pathOf = (tutorId: string) => `/v1/tutors/${tutorId}/travel`;
const formOf = ({ lat, lng }: Point) => new URLSearchParams({ lat: String(lat), lng: String(lng) });

/** Null without a place, while asking, and when it cannot be told; booking-service checks again. */
export const useReach = (tutorId: string, place: Point | null) => useLoad<Reach>(place && pathOf(tutorId), place ? formOf(place).toString() : undefined).data;

/** Why this tutor cannot be booked to teach there, or null. */
export async function outOfReach(tutorId: string, place: Point): Promise<string | null> {
  const { set, within, km } = await api<Reach>(pathOf(tutorId), { method: "POST", body: formOf(place) });
  return !set ? "Gia sư chưa khai phạm vi dạy trực tiếp nên chưa nhận học trực tiếp được."
    : within ? null : `${fmtKm(km!)} (đường thẳng) từ nơi gia sư dạy, ngoài phạm vi gia sư nhận. Hãy chọn nơi khác hoặc học trực tuyến.`;
}
