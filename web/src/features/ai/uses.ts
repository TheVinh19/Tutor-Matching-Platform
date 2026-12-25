import type { AiFeature, AiStatus } from "@/types/api";

/** What the account has left today for one feature: its own limit or the one of all features together, whichever ends first. */
export function usesLeft(status: AiStatus, feature: AiFeature): number {
  const own = status.features.find((f) => f.feature === feature);
  return own ? Math.min(own.remainingToday, status.remainingToday) : 0;
}

/** Whether the operation still has its use. The id alone does not say so: a use nobody goes on with is given back. */
export const isHeld = (status: AiStatus, operationId: string | undefined) => operationId !== undefined && status.heldOperations.includes(operationId);

/** Why the feature cannot be used now; null when it can. held: an operation under way has its use already, see isHeld. */
export function blocked(status: AiStatus, feature: AiFeature, held = false): "OFF" | "FEATURE_OFF" | "NO_USES" | null {
  if (!status.enabled) return "OFF";
  if (!status.features.some((f) => f.feature === feature && f.enabled)) return "FEATURE_OFF";
  return !held && usesLeft(status, feature) === 0 ? "NO_USES" : null;
}

/** Fired on window by a page that has its own button for the assistant. */
export const OPEN_ASSISTANT = "giasu-open-assistant";

/**
 * Pages without the assistant's button: a learner answering questions, the exam editor, which has its own AI column, and a conversation
 * with staff, where it would cover the message box.
 */
export const hidesAssistant = (path: string) => /^\/(learner\/(exams|practice)|tutor\/exams\/drafts|(learner|tutor)\/support)\/[^/]+/.test(path);
