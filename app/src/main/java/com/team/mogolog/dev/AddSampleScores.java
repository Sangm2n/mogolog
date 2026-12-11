package com.team.mogolog.dev;

import com.google.android.gms.tasks.OnSuccessListener;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.team.mogolog.model.Exam;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Score;
import com.team.mogolog.model.Subjects;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

public class AddSampleScores {

    private static final int PEOPLE = 30;

    // 샘플 사용자가 고르는 탐구 4과목 (사탐 2, 과탐 2)
    private static final String[] INQUIRIES = {"생활과윤리", "사회문화", "생명과학1", "지구과학1"};

    // 탐구 2과목 조합 6가지 → 5명씩 나누면 과목마다 정확히 15명
    private static final int[][] PAIRS = {{0, 1}, {2, 3}, {0, 2}, {1, 3}, {0, 3}, {1, 2}};

    private static final Random random = new Random(2026); // 매번 같은 샘플이 나오도록 고정
    private static boolean started = false;                 // 앱 한 번 실행에 한 번만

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

    // 성적 하나 저장 (시험에 없는 과목이면 건너뜀)
    private static void addScore(FirebaseFirestore db, String uid, Exam exam,
                                 String subject, String elective, double skill) {
        if (!exam.getSubjects().contains(subject)) return;
        Integer count = exam.getQuestionCounts().get(subject);
        if (count == null) return;

        int max = maxScore(subject);
        List<Integer> wrong = makeWrong(count, skill);
        int raw = max - wrong.size() * max / count;

        Score score = new Score();
        score.setUid(uid);
        score.setExamId(exam.getId());
        score.setSubject(subject);
        score.setElective(elective);
        score.setRawScore(raw);
        score.setWrongNumbers(wrong);
        score.setStatsIncluded(true);

        db.collection(FirestorePaths.SCORES)
                .document(Score.makeId(uid, exam.getId(), subject)).set(score);
    }

    // 이미 치러진 시험 전부에 샘플 30명 성적 넣기
    private static void addAll(FirebaseFirestore db, List<Exam> exams) {
        for (int i = 1; i <= PEOPLE; i++) {
            String uid = String.format(Locale.KOREA, "sample_%02d", i);

            // 선택과목을 번호 순서대로 고르게 나누기 (국어 15·15, 수학 10·10·10, 탐구 과목마다 15)
            String korean = Subjects.KOREAN_ELECTIVES[i % 2];
            String math = Subjects.MATH_ELECTIVES[i % 3];
            int[] pair = PAIRS[(i - 1) % 6];
            String inquiry1 = INQUIRIES[pair[0]];
            String inquiry2 = INQUIRIES[pair[1]];

            double base = 0.4 + random.nextDouble() * 1.2; // 사람마다 기본 실력 0.4(잘함) ~ 1.6(못함)

            for (Exam exam : exams) {
                double skill = base * (0.85 + random.nextDouble() * 0.3); // 시험마다 조금씩 다르게
                addScore(db, uid, exam, "국어", korean, skill);
                addScore(db, uid, exam, "수학", math, skill);
                addScore(db, uid, exam, "영어", null, skill);
                addScore(db, uid, exam, "한국사", null, skill);
                addScore(db, uid, exam, inquiry1, null, skill);
                addScore(db, uid, exam, inquiry2, null, skill);
            }
        }
    }

    // 1) 예전 샘플 성적 지우기 → 2) 치러진 시험 불러오기 → 3) 새 샘플 넣기
    /* ExamListFragment에서 AddSampleScores.seed() 한 번 실행 후
       Firebase에서 확인하면 지워줘야함. */
    public static void seed() {
        if (started) return;
        started = true;

        final FirebaseFirestore db = FirebaseFirestore.getInstance();
        db.collection(FirestorePaths.SCORES)
                .whereGreaterThanOrEqualTo("uid", "sample_")
                .whereLessThan("uid", "sample_~")
                .get()
                .addOnSuccessListener(new OnSuccessListener<QuerySnapshot>() {
                    @Override
                    public void onSuccess(QuerySnapshot old) {
                        for (DocumentSnapshot doc : old.getDocuments()) {
                            doc.getReference().delete();
                        }
                        loadExamsAndAdd(db);
                    }
                });
    }

    private static void loadExamsAndAdd(final FirebaseFirestore db) {
        final String today = new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(new Date());
        db.collection(FirestorePaths.EXAMS)
                .get()
                .addOnSuccessListener(new OnSuccessListener<QuerySnapshot>() {
                    @Override
                    public void onSuccess(QuerySnapshot result) {
                        List<Exam> exams = new ArrayList<>();
                        for (DocumentSnapshot doc : result.getDocuments()) {
                            Exam exam = doc.toObject(Exam.class);
                            if (exam == null || exam.getDate() == null) continue;
                            if (exam.getSubjects() == null || exam.getQuestionCounts() == null) continue;
                            if (exam.getDate().compareTo(today) <= 0) exams.add(exam); // 아직 안 본 시험은 제외
                        }
                        addAll(db, exams);
                    }
                });
    }
}
