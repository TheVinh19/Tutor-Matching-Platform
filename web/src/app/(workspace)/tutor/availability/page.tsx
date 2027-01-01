import { AvailabilityEditor } from "@/features/booking/availability-editor";
import { TrialSettings } from "@/features/trials/trial-settings";

export default function Page() {
  return (
    <div className="grid grid-cols-[minmax(0,1fr)] gap-6">
      <div><AvailabilityEditor /></div>
      <TrialSettings />
    </div>
  );
}
