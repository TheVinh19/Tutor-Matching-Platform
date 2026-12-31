package vn.giasu.tutor.search;

import java.util.List;
import java.util.UUID;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.profiles.ProfileStore.Profile;

/** What a tutor card shows, in search results and in recommendations. distanceKm: only for lessons in person at a place the learner named. */
public record SearchItem(UUID accountId, String fullName, String bio, Mode teachingMode, int rank,
                         List<ProfileStore.SubjectLevel> subjects, String ward, String province, Integer distanceKm, String avatarUrl, String headline) {
    public static SearchItem of(Profile p, Integer distanceKm) {
        return new SearchItem(p.accountId(), p.fullName(), p.content().bio(), p.teachingMode(), p.rank(), p.subjects(),
                p.reach() == null ? null : p.reach().ward(), p.reach() == null ? null : p.reach().province(), distanceKm, ProfileStore.photoUrl(p.content().avatarId()), p.content().headline());
    }
}
