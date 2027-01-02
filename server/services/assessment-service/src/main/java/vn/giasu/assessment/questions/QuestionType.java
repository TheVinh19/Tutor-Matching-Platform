package vn.giasu.assessment.questions;

/** MULTIPLE_CHOICE has one right option. Only an essay is marked by a person. */
public enum QuestionType {
    MULTIPLE_CHOICE, MULTI_SELECT, TRUE_FALSE, SHORT_ANSWER, ESSAY;

    public boolean essay() { return this == ESSAY; }

    public boolean lettered() { return this == MULTIPLE_CHOICE || this == MULTI_SELECT || this == TRUE_FALSE; }
}
