import { call, demo, until } from "./helpers";

/** A stack that was just started answers only after a while. */
export default () => until("the stack to answer", async () => {
  try {
    const learner = await demo("learner1");
    await Promise.all(["/bookings/plans/me", "/tutors/search?size=1", "/notifications/me"].map((path) => call(learner, "GET", path)));
    return true;
  } catch { return false; }
});
