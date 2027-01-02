package vn.giasu.assessment.exams;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import vn.giasu.assessment.questions.Marking;
import vn.giasu.assessment.questions.QuestionBody;
import vn.giasu.assessment.questions.QuestionBody.Rule;
import vn.giasu.assessment.questions.QuestionType;

/** What an exam is made of: for the learner before it begins and for the tutor who gives it. */
public final class Parts {
    /** groups: its kinds of questions, in the order they come first. */
    public record Part(String title, String instructions, double points, List<Group> groups) {}
    /** rule: how statements and several right options are marked. points: of all these questions together. */
    public record Group(QuestionType type, Rule rule, int count, double points) {}
    /** own: see {@link Points.Item}. */
    public record Question(UUID id, UUID sectionId, Double own, QuestionType type, QuestionBody body) {}
    private record Kind(QuestionType type, Rule rule) {}

    private Parts() {}

    public static List<Part> of(Layout layout, List<Question> questions) {
        Map<UUID, Double> max = Points.max(layout, questions.stream().map(q -> new Points.Item(q.id(), q.sectionId(), q.own())).toList());
        List<Part> parts = new ArrayList<>();
        for (int i = 0; i < layout.sections().size(); i++) {
            int section = i;
            Map<Kind, List<Double>> kinds = new LinkedHashMap<>();
            questions.stream().filter(q -> layout.indexOf(q.sectionId()) == section)
                    .forEach(q -> kinds.computeIfAbsent(new Kind(q.type(), Marking.rule(q.type(), q.body())), k -> new ArrayList<>()).add(max.get(q.id())));
            List<Group> groups = kinds.entrySet().stream().map(k -> new Group(k.getKey().type(), k.getKey().rule(), k.getValue().size(), sum(k.getValue()))).toList();
            parts.add(new Part(layout.sections().get(i).title(), layout.sections().get(i).instructions(),
                    sum(kinds.values().stream().flatMap(List::stream).toList()), groups));
        }
        return parts;
    }

    private static double sum(List<Double> points) { return Scoring.score(points.stream().mapToDouble(Double::doubleValue).sum()); }
}
