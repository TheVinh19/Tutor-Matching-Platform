package vn.giasu.tutor.search;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vn.giasu.tutor.profiles.ProfileStore;

/** Conditions on tutor_profiles p that search and recommendations share: public profile, an approved subject at the level, rank. */
public record TutorFilter(String where, Map<String, Object> params) {
    /** Any argument may be null or, for a list, empty: then it does not filter. Several subjects: at least one matches. */
    public static TutorFilter of(List<String> subjects, String level, List<Integer> ranks) {
        // P12: public only with at least one approved teaching video.
        StringBuilder where = new StringBuilder(" WHERE p.status = 'APPROVED'"
                + " AND EXISTS (SELECT 1 FROM tutor_videos v WHERE v.account_id = p.account_id AND " + ProfileStore.PUBLIC_VIDEO + ")");
        Map<String, Object> params = new HashMap<>();
        if (subjects != null && !subjects.isEmpty()) {
            where.append(" AND EXISTS (SELECT 1 FROM tutor_subjects s WHERE s.account_id = p.account_id AND s.status = 'APPROVED' AND s.subject_code IN (:subjects)")
                    .append(level != null ? " AND s.level_code = :level)" : ")");
            params.put("subjects", subjects);
        } else if (level != null) {
            where.append(" AND EXISTS (SELECT 1 FROM tutor_subjects s WHERE s.account_id = p.account_id AND s.status = 'APPROVED' AND s.level_code = :level)");
        }
        if (level != null) params.put("level", level);
        if (ranks != null && !ranks.isEmpty()) {
            where.append(" AND p.rank IN (:ranks)");
            params.put("ranks", ranks);
        }
        return new TutorFilter(where.toString(), params);
    }
}
