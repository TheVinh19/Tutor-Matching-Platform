import { paymentOf } from "../booking/last-payment.ts";
import type { Charge } from "@/types/api";

/**
 * Makes an invoice, unless the last one turns out to be paid, or looked into by VNPAY: another tab may have paid since this page was opened. Gives null
 * then. When the last invoice cannot be read nothing is made, and the error goes to the caller.
 */
export async function payOnce(last: () => Promise<Pick<Charge, "status" | "failReason"> | null>, make: () => Promise<Charge>): Promise<Charge | null> {
  const before = await last();
  return before && paymentOf(before) !== "none" ? null : make();
}
