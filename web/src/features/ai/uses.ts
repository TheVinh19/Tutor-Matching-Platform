import type { AiFeature, AiStatus } from "@/types/api";

/** What the account has left today for one feature: its own limit or the one of all features together, whichever ends first. */
export function usesLeft(status: AiStatus, feature: AiFeature): number {
  const own = status.features.find((f) => f.feature === feature);
  return own ? Math.min(own.remainingToday, status.remainingToday) : 0;
}

/** Why the feature cannot be used now; null when it can. held: an operation under way has its use already. */
export function blocked(status: AiStatus, feature: AiFeature, held = false): "OFF" | "FEATURE_OFF" | "NO_USES" | null {
  if (!status.enabled) return "OFF";
  if (!status.features.some((f) => f.feature === feature && f.enabled)) return "FEATURE_OFF";
  return !held && usesLeft(status, feature) === 0 ? "NO_USES" : null;
}
