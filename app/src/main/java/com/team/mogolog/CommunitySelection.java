package com.team.mogolog;

import android.os.Bundle;

import com.team.mogolog.model.Exam;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Subjects;

import java.util.Arrays;

/** The same scope is used for navigation, restored selectors, and the posts query. */
final class CommunitySelection {
    private static final String ELECTIVE = "elective";
    final String examId;
    final String subject;
    final String elective;
    final int questionNumber;

    private CommunitySelection(String examId, String subject, String elective, int questionNumber) {
        this.examId = examId;
        this.subject = subject;
        this.elective = elective;
        this.questionNumber = questionNumber;
    }

    static CommunitySelection create(String examId, String subject, String elective, int number) {
        if (examId == null || examId.trim().isEmpty()
                || subject == null || subject.trim().isEmpty() || number < 0) return null;
        boolean korean = Subjects.COMMON[0].equals(subject);
        boolean math = Subjects.COMMON[1].equals(subject);
        if (!korean && !math || number > 0 && number <= (korean ? 34 : 22)) {
            // A score carries the elective for the whole subject, including common questions.
            elective = null;
        }
        if (elective != null && elective.isEmpty()) elective = null;
        if (korean || math) {
            String[] choices = korean ? Subjects.KOREAN_ELECTIVES : Subjects.MATH_ELECTIVES;
            if (elective != null && !Arrays.asList(choices).contains(elective)) return null;
            if (number > (korean ? 34 : 22) && elective == null) return null;
        }
        return new CommunitySelection(examId, subject, elective, number);
    }

    boolean matches(Exam exam) {
        if (exam == null || !examId.equals(exam.getId()) || exam.getSubjects() == null
                || !exam.getSubjects().contains(subject) || exam.getQuestionCounts() == null) return false;
        Integer count = exam.getQuestionCounts().get(subject);
        return count != null && count > 0 && questionNumber <= count;
    }

    Bundle toBundle() {
        Bundle result = new Bundle();
        result.putString(FirestorePaths.EXTRA_EXAM_ID, examId);
        result.putString(FirestorePaths.EXTRA_SUBJECT, subject);
        result.putString(ELECTIVE, elective);
        result.putInt(FirestorePaths.EXTRA_QUESTION_NUMBER, questionNumber);
        return result;
    }

    static CommunitySelection fromBundle(Bundle bundle) {
        return bundle == null ? null : create(bundle.getString(FirestorePaths.EXTRA_EXAM_ID),
                bundle.getString(FirestorePaths.EXTRA_SUBJECT), bundle.getString(ELECTIVE),
                bundle.getInt(FirestorePaths.EXTRA_QUESTION_NUMBER, -1));
    }
}
