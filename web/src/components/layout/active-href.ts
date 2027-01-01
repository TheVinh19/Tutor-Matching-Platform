/** The menu href that owns pathname: the longest one equal to it or a whole-segment prefix of it. The pages of a plan are those of its course, a lesson is on the timetable, a trial is a request. */
export function activeHref(url: string, hrefs: readonly string[]): string | null {
  const pathname = url.replace(/^\/(learner|tutor)\/plans(?=\/|$)/, "/$1/courses").replace(/^\/(learner|tutor)\/sessions(?=\/|$)/, "/$1/schedule")
    .replace(/^\/(learner|tutor)\/trials(?=\/|$)/, "/$1/requests");
  let best: string | null = null;
  for (const h of hrefs) {
    if ((pathname === h || pathname.startsWith(h + "/")) && h.length > (best?.length ?? -1)) best = h;
  }
  return best;
}
