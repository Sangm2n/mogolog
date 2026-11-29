package com.team.mogolog;

import static org.junit.Assert.*;

import com.team.mogolog.model.Exam;
import org.junit.Test;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public class CommunitySelectionTest {
    @Test public void commonQuestionsIgnoreTheElectiveStoredOnTheScore() {
        assertNull(CommunitySelection.create("exam", "국어", "언어와매체", 34).elective);
        assertNull(CommunitySelection.create("exam", "수학", "미적분", 22).elective);
        assertNull(CommunitySelection.create("exam", "영어", "미적분", 23).elective);
    }

    @Test public void electiveQuestionsKeepTheExactElective() {
        assertEquals("언어와매체", CommunitySelection.create("exam", "국어", "언어와매체", 35).elective);
        assertEquals("미적분", CommunitySelection.create("exam", "수학", "미적분", 23).elective);
        assertNull(CommunitySelection.create("exam", "수학", null, 23));
        assertNull(CommunitySelection.create("exam", "국어", "미적분", 35));
    }

    @Test public void targetMustExistInTheRequestedExam() {
        Exam exam = exam();
        assertTrue(CommunitySelection.create("exam", "수학", "미적분", 30).matches(exam));
        assertFalse(CommunitySelection.create("other", "수학", "미적분", 30).matches(exam));
        assertFalse(CommunitySelection.create("exam", "수학", "미적분", 31).matches(exam));
        assertFalse(CommunitySelection.create("exam", "물리학1", null, 1).matches(exam));
        assertFalse(CommunitySelection.create("exam", "수학", null, 1).matches(null));
    }

    @Test public void restoredAllQuestionsPreserveTheSelectedScope() {
        CommunitySelection selection = CommunitySelection.create("exam", "수학", "기하", 0);
        assertEquals("기하", selection.elective);
        assertTrue(selection.matches(exam()));
        assertNull(CommunitySelection.create("", "수학", null, 1));
        assertNull(CommunitySelection.create("exam", " ", null, 1));
        assertNull(CommunitySelection.create("exam", "수학", null, -1));
    }

    private Exam exam() {
        Exam exam = new Exam();
        exam.setId("exam");
        exam.setSubjects(Arrays.asList("국어", "수학", "영어"));
        Map<String, Integer> counts = new HashMap<>();
        counts.put("국어", 45); counts.put("수학", 30); counts.put("영어", 45);
        exam.setQuestionCounts(counts);
        return exam;
    }
}
