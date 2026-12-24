export { cn } from "cn"

/** Vietnamese names end with the given name, so its first letter is the avatar initial. */
export function initials(name: string): string {
  return name.trim().split(/\s+/).at(-1)?.charAt(0).toUpperCase() || "?";
}
