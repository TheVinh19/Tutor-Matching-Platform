import { HOME_BY_ROLE, type Role } from "../../lib/session.ts";

/** The roles people can sign up for. */
export type NewRole = "LEARNER" | "TUTOR";
/** What Google or Facebook says about the person, for display only: the backend reads the email from the token itself. */
export type Person = { name?: string; picture?: string; email?: string };

/** Where a new tutor fills in the profile. The only place that names it for this purpose. */
export const TUTOR_ONBOARDING = "/tutor/teaching-profile";

const HERE = "http://lumi.invalid";
/** Open to every role. */
const PUBLIC = ["/tutors", "/help"];
const within = (path: string, root: string) => path === root || path.startsWith(`${root}/`);

/** next as a path on this site, or null when it leads elsewhere. */
export function safeNext(next: string | null | undefined): string | null {
  if (!next?.startsWith("/") || /[\\\u0000-\u001f\u007f]/.test(next)) return null;
  try {
    const url = new URL(next, HERE);
    // "/..//evil.com" becomes "//evil.com" once the dots are resolved.
    return url.origin === HERE && !url.pathname.startsWith("//") ? url.pathname + url.search + url.hash : null;
  } catch {
    return null;
  }
}

/** The page after signing in. Only for finding the way: the services check every request themselves. isNew: the account was made just now. */
export function landing(role: Role, next: string | null | undefined, isNew = false): string {
  if (isNew && role === "TUTOR") return TUTOR_ONBOARDING;
  const path = safeNext(next);
  if (!path) return HOME_BY_ROLE[role];
  const { pathname } = new URL(path, HERE);
  return [...PUBLIC, HOME_BY_ROLE[role]].some((root) => within(pathname, root)) ? path : HOME_BY_ROLE[role];
}

/** A link between the sign-in pages; empty values are left out, and so is a next that leads off the site. */
export function authLink(path: "/login" | "/register" | "/verify-email" | "/forgot-password" | "/reset-password", { next, ...rest }: {
  next?: string | null; role?: NewRole; email?: string; sentAt?: number; reset?: "success";
} = {}): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries({ ...rest, next: safeNext(next) })) if (value) params.set(key, String(value));
  return params.size ? `${path}?${params}` : path;
}

/** The tutor's page that opens the booking dialog by itself. */
export const bookingPath = (tutorId: string) => `/tutors/${tutorId}?book=1`;
export function isBooking(next: string | null | undefined): boolean {
  const path = safeNext(next);
  if (!path) return false;
  const { pathname, searchParams } = new URL(path, HERE);
  return pathname.startsWith("/tutors/") && searchParams.get("book") === "1";
}

/** Name, picture and email in a Google ID token, not verified here. Whatever is missing stays missing. */
export function googlePerson(credential: string): Person {
  try {
    const bytes = Uint8Array.from(atob(credential.split(".")[1].replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
    return person(JSON.parse(new TextDecoder().decode(bytes)));
  } catch {
    return {};
  }
}

export function person({ name, picture, email }: Record<string, unknown>): Person {
  const text = (value: unknown) => (typeof value === "string" && value.trim() ? value : undefined);
  const url = text(picture);
  return { name: text(name), picture: url?.startsWith("https://") ? url : undefined, email: text(email) };
}
