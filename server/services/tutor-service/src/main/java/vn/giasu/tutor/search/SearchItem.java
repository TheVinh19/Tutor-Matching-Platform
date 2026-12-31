package vn.giasu.tutor.search;

import java.util.List;
import java.util.UUID;
import vn.giasu.tutor.profiles.ProfileStore;
import vn.giasu.tutor.profiles.ProfileStore.Mode;
import vn.giasu.tutor.profiles.ProfileStore.Profile;

/** What a tutor card shows, in search results and in recommendations. */
public record SearchItem(UUID accountId, String fullName, String bio, Mode teachingMode, int rank,
                         List<ProfileStore.SubjectLevel> subjects, List<String> areaCodes, String avatarUrl, String headline) {
    public static SearchItem of(Profile p) {
        return new SearchItem(p.accountId(), p.fullName(), p.content().bio(), p.teachingMode(), p.rank(), p.subjects(), p.areaCodes(),
                ProfileStore.photoUrl(p.content().avatarId()), p.content().headline());
    }
}
