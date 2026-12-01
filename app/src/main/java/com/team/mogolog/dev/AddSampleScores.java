package com.team.mogolog.dev;

import com.google.firebase.firestore.FirebaseFirestore;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Score;
import com.team.mogolog.model.Subjects;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class AddSampleScores {

    // 샘플을 넣을 시험 (27수능, 26년 10월 학평, 대성 10월)
    private static final String[] EXAMS = {"2026-11-kice", "2026-10-edu", "2026-10-daesung-premium"};

    // 샘플 사용자가 고를 탐구 (통계가 10명 이상 모이도록 4과목만)
    private static final String[] INQUIRIES = {"생활과윤리", "사회문화", "생명과학1", "지구과학1"};

    private static final Random random = new Random(2026); // 매번 같은 샘플이 나오도록 고정

    // 과목별 문항 수 (AddExam과 같음)
    private static int questionCount(String subject) {
        if (subject.equals("국어") || subject.equals("영어")) return 45;
        if (subject.equals("수학")) return 30;
        return 20;
    }

    // 과목별 만점
    private static int maxScore(String subject) {
        if (subject.equals("국어") || subject.equals("수학") || subject.equals("영어")) return 100;
        return 50;
    }

    // 실력(skill)이 낮을수록, 뒷번호일수록 많이 틀리게 틀린 문항 만들기
    private static List<Integer> makeWrong(int count, double skill) {
        List<Integer> wrong = new ArrayList<>();
        for (int q = 1; q <= count; q++) {
            double chance = (0.05 + 0.5 * q / count) * skill;
            if (random.nextDouble() < chance) wrong.add(q);
        }
        return wrong;
    }

    // 성적 하나 저장
    private static void addScore(FirebaseFirestore db, String uid, String examId,
                                 String subject, String elective, double skill) {
        int count = questionCount(subject);
        int max = maxScore(subject);
        List<Integer> wrong = makeWrong(count, skill);
        int raw = max - wrong.size() * max / count;

        Score score = new Score();
        score.setUid(uid);
        score.setExamId(examId);
        score.setSubject(subject);
        score.setElective(elective);
        score.setRawScore(raw);
        score.setWrongNumbers(wrong);
        score.setStatsIncluded(true);

        db.collection(FirestorePaths.SCORES).document(Score.makeId(uid, examId, subject)).set(score);
    }

    // 샘플 30명 × 시험 3개 × 6과목 저장
    /* ExamListFragment에서 AddSampleScores.seed() 한 번 실행 후
       Firebase에서 확인하면 지워줘야함. */
    public static void seed() {
        FirebaseFirestore db = FirebaseFirestore.getInstance();

        for (int i = 1; i <= 30; i++) {
            String uid = String.format("sample_%02d", i);

            // 사람마다 선택과목은 시험이 바뀌어도 그대로
            String korean = Subjects.KOREAN_ELECTIVES[random.nextInt(2)];
            String math = Subjects.MATH_ELECTIVES[random.nextInt(3)];
            int first = random.nextInt(4);
            int second = (first + 1 + random.nextInt(3)) % 4;
            String inquiry1 = INQUIRIES[first];
            String inquiry2 = INQUIRIES[second];

            for (String examId : EXAMS) {
                double skill = 0.3 + random.nextDouble() * 1.4; // 0.3(잘함) ~ 1.7(못함)
                addScore(db, uid, examId, "국어", korean, skill);
                addScore(db, uid, examId, "수학", math, skill);
                addScore(db, uid, examId, "영어", null, skill);
                addScore(db, uid, examId, "한국사", null, skill);
                addScore(db, uid, examId, inquiry1, null, skill);
                addScore(db, uid, examId, inquiry2, null, skill);
            }
        }
    }
}
