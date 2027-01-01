package vn.giasu.tutor.search;

import java.util.List;
import java.util.UUID;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.Mode;

/**
 * What a tutor card shows, in search results and in recommendations; made by {@link TutorCards}. distanceKm: only for lessons in person at a
 * place the learner named. fees and freeDays: null while the service that knows them does not answer, per mode the tutor teaches otherwise.
 */
public record SearchItem(UUID accountId, String fullName, String bio, Mode teachingMode, int rank,
                         List<ProfileStore.SubjectLevel> subjects, String ward, String province, Integer distanceKm, String avatarUrl, String headline,
                         int reviewCount, int taughtSessions, boolean newcomer, List<Fee> fees, List<FreeDays> freeDays) {
    /** perSession: VND for 120 minutes at the tutor's rank now, an estimate like the tuition on the profile. */
    public record Fee(Mode mode, long perSession) {}
    /** Weekdays (1-7) with room for a session every week of the next four; empty when there is none. */
    public record FreeDays(Mode mode, List<Integer> days) {}
}
