import type { ChatTurn } from "@/types/api";

/** An answered question; what is still on its way cannot be sent to staff. */
export type Sendable = Pick<ChatTurn, "id" | "question" | "answer" | "scope" | "createdAt">;

const MAX_TURNS = 10; // ai-service takes no more
const RECENT = 30 * 60_000;

/**
 * What to offer when somebody asks for staff at one question: that one and the latest of the last 30 minutes of the conversation, oldest first.
 * Questions about something else than Lumi are left out.
 */
export function turnsToSend(turns: Sendable[], at: Sendable): Sendable[] {
  const since = Math.max(...turns.map((t) => Date.parse(t.createdAt))) - RECENT;
  const others = turns.filter((t) => t.id !== at.id && t.scope !== "OUT_OF_SCOPE" && Date.parse(t.createdAt) >= since).slice(1 - MAX_TURNS);
  return turns.filter((t) => t.id === at.id || others.includes(t));
}
