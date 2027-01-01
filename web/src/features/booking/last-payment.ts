import { isUnverified } from "../../config/labels.ts";
import type { Charge } from "@/types/api";

/**
 * verifying: VNPAY is looking into it. unknown: not loaded yet, payment did not answer, or the plan
 * does not know yet that it is paid. none: nothing stands in the way of paying.
 */
export type LastPayment = "none" | "verifying" | "unknown";

export const paymentOf = (charge: Pick<Charge, "status" | "failReason">): LastPayment => (isUnverified(charge) ? "verifying" : charge.status === "PAID" ? "unknown" : "none");

/** Asks to pay only where paying is known to be right; otherwise the same page is offered for a look. */
export const mayUrge = (p: { lastPayment?: LastPayment }) => p.lastPayment === undefined || p.lastPayment === "none";
