package vn.giasu.assessment.exams;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import vn.giasu.assessment.questions.QuestionBody.Format;

/** The sections of a draft or an exam and the texts that several of its questions share (stimuli). */
public record Layout(List<Section> sections, List<Stimulus> stimuli) {
    /** points: what the section is worth; empty when every question has points of its own. shuffle: its questions may be mixed. */
    public record Section(UUID id, String title, String instructions, Double points, boolean shuffle) {
        public Section {
            title = title == null ? "" : title;
            instructions = instructions == null ? "" : instructions;
        }
    }
    public record Stimulus(UUID id, UUID sectionId, Format format, String content) {
        public Stimulus { if (format == null) format = Format.PLAIN; }
    }
    /** Where a question stands. */
    public record Place(UUID id, UUID sectionId, UUID stimulusId) {}

    private static final JsonMapper JSON = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
    /** Every draft and exam that says nothing else. */
    public static final Layout DEFAULT = new Layout(List.of(new Section(null, "", "", Scoring.FULL, true)), List.of());

    public Layout {
        sections = List.copyOf(sections);
        stimuli = stimuli == null ? List.of() : List.copyOf(stimuli);
    }

    public static Layout of(String json) { return json == null ? DEFAULT : JSON.readValue(json, Layout.class); }

    /** Null for the usual layout. */
    public String json() { return equals(DEFAULT) ? null : JSON.writeValueAsString(this); }

    /** A question that names no section of this layout belongs to the first. */
    public int indexOf(UUID section) {
        return Math.max(0, IntStream.range(0, sections.size()).filter(i -> Objects.equals(sections.get(i).id(), section)).findFirst().orElse(0));
    }

    public boolean has(UUID section) { return sections.stream().anyMatch(s -> Objects.equals(s.id(), section)); }

    public Stimulus stimulus(UUID id) { return id == null ? null : stimuli.stream().filter(s -> s.id().equals(id)).findFirst().orElse(null); }

    public Layout with(Collection<Stimulus> texts) { return new Layout(sections, List.copyOf(texts)); }

    /** The questions section by section, those that share a text next to each other, and else in the order they came. */
    public List<Place> tidy(List<Place> places) {
        List<Place> ordered = new ArrayList<>();
        for (int i = 0; i < sections.size(); i++) {
            Map<Object, List<Place>> groups = new LinkedHashMap<>();
            for (Place p : places) {
                if (indexOf(p.sectionId()) == i) groups.computeIfAbsent(p.stimulusId() == null ? p.id() : p.stimulusId(), k -> new ArrayList<>()).add(p);
            }
            groups.values().forEach(ordered::addAll);
        }
        return ordered;
    }
}
