package com.team.mogolog;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.tasks.OnSuccessListener;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.team.mogolog.databinding.ActivityExamDetailBinding;
import com.team.mogolog.databinding.ItemDetailNumberBinding;
import com.team.mogolog.databinding.ItemExamInputChipBinding;
import com.team.mogolog.model.Exam;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.Score;
import com.team.mogolog.model.Subjects;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ExamDetailActivity extends AppCompatActivity {
    ActivityExamDetailBinding binding;

    private String examId; // intent로 받아올 시험 id
    private Exam exam;

    private Map<String, Score> scores = new HashMap<>(); // 과목 이름 → 내 성적
    private List<String> subjects = new ArrayList<>();   // 칩에 보여줄 과목들
    private String subject;                              // 지금 고른 과목
    private boolean showAll = false;                     // 전체 문항 보기 중인지
    private List<Integer> numbers = new ArrayList<>();   // 목록에 보여줄 문항 번호
    private Map<String, Boolean> doneMap = new HashMap<>(); // "과목_번호" → 정리 완료 여부
    private Map<Integer, Integer> wrongCount = new HashMap<>(); // 문항 번호 → 틀린 사람 수
    private int people = 0;                                       // 통계에 들어간 사람 수
    private int rankTotal = 0;                                    // 상위 % 계산할 때 전체 인원 (통계 미동의면 나까지 +1)

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());

        binding = ActivityExamDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        // intent에서 시험 id 꺼내기
        examId = getIntent().getStringExtra(FirestorePaths.EXTRA_EXAM_ID);

        binding.examDetailBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        binding.examDetailEdit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(ExamDetailActivity.this, ExamInputActivity.class);
                intent.putExtra(FirestorePaths.EXTRA_EXAM_ID, examId);
                startActivity(intent);
            }
        });

        FirebaseFirestore.getInstance()
                .collection(FirestorePaths.EXAMS)
                .document(examId)
                .get()
                .addOnSuccessListener(new OnSuccessListener<DocumentSnapshot>() {
                    @Override
                    public void onSuccess(DocumentSnapshot doc) {
                        exam = doc.toObject(Exam.class);
                        binding.examDetailName.setText(exam.getName());
                        binding.examDetailDate.setText(exam.getDate());
                        showTypeBadge();
                    }
                });

        binding.examDetailSubjectRecycler.setLayoutManager(
                new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));

        binding.examDetailQuestionRecycler.setLayoutManager(new LinearLayoutManager(this));

        // 틀린 문항만 <-> 전체 문항 바꾸기
        binding.examDetailShowAll.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton button, boolean isChecked) {
                showAll = isChecked;
                showQuestions();
            }
        });

    }

    // 화면에 돌아올 때마다 성적·정리 상태 다시 불러오기 (성적 수정 후 반영)
    @Override
    protected void onResume() {
        super.onResume();
        loadScores();
        loadNotes();
    }

    // 시험 종류에 따라 배지 글자,색 바꾸기
    void showTypeBadge() {
        binding.examDetailType.setText(exam.getType());
        if ("교육청".equals(exam.getType())) {
            binding.examDetailType.setBackgroundResource(R.drawable.bg_badge_education);
            binding.examDetailType.setTextColor(ContextCompat.getColor(this, R.color.badge_education_text));
        } else if ("사설".equals(exam.getType())) {
            binding.examDetailType.setBackgroundResource(R.drawable.bg_badge_private);
            binding.examDetailType.setTextColor(ContextCompat.getColor(this, R.color.badge_private_text));
        } else {
            binding.examDetailType.setBackgroundResource(R.drawable.bg_badge_kice);
            binding.examDetailType.setTextColor(ContextCompat.getColor(this, R.color.badge_kice_text));
        }
    }

    // 이 시험에서 내가 저장한 성적 불러오기
    void loadScores() {
        String uid = FirebaseAuth.getInstance().getUid();
        FirebaseFirestore.getInstance()
                .collection(FirestorePaths.SCORES)
                .whereEqualTo("uid", uid)
                .whereEqualTo("examId", examId)
                .get()
                .addOnSuccessListener(new OnSuccessListener<QuerySnapshot>() {
                    @Override
                    public void onSuccess(QuerySnapshot result) {
                        scores.clear();
                        subjects.clear();
                        for (DocumentSnapshot doc : result.getDocuments()) {
                            Score score = doc.toObject(Score.class);
                            scores.put(score.getSubject(), score);
                        }

                        // 국어·수학·영어·한국사 먼저, 그다음 탐구
                        for (String name : Subjects.COMMON) {
                            if (scores.containsKey(name)) subjects.add(name);
                        }
                        for (String name : scores.keySet()) {
                            if (!subjects.contains(name)) subjects.add(name);
                        }

                        binding.examDetailSubjectRecycler.setAdapter(new SubjectAdapter());
                        if (subjects.contains(subject)) {
                            selectSubject(subject);
                        } else if (subjects.size() > 0) {
                            selectSubject(subjects.get(0));
                        }
                    }
                });
    }

    // 이 시험의 오답 정리 상태 불러오기
    void loadNotes() {
        String uid = FirebaseAuth.getInstance().getUid();
        FirebaseFirestore.getInstance()
                .collection(FirestorePaths.NOTES)
                .whereEqualTo("uid", uid)
                .whereEqualTo("examId", examId)
                .get()
                .addOnSuccessListener(new OnSuccessListener<QuerySnapshot>() {
                    @Override
                    public void onSuccess(QuerySnapshot result) {
                        doneMap.clear();
                        for (DocumentSnapshot doc : result.getDocuments()) {
                            Note note = doc.toObject(Note.class);
                            doneMap.put(note.getSubject() + "_" + note.getQuestionNumber(), note.isDone());
                        }
                        if (subject != null) showQuestions();
                    }
                });
    }

    // 과목을 고르면 점수 카드 바꾸기
    void selectSubject(String name) {
        subject = name;
        binding.examDetailSubjectRecycler.getAdapter().notifyDataSetChanged();

        Score score = scores.get(name);

        String label = "내 점수";
        if (score.getElective() != null) label = "내 점수 · " + score.getElective();
        binding.examDetailScoreLabel.setText(label);

        binding.examDetailRawScore.setText(score.getRawScore() + "점");
        if (score.getGrade() != null) {
            binding.examDetailGrade.setText(score.getGrade() + "등급");
        } else {
            binding.examDetailGrade.setText("");
        }

        // 통계는 불러오기 전까지 숨기기
        people = 0;
        wrongCount.clear();
        showStats(0, 0);
        loadStats();

        showQuestions();
    }

    // 같은 시험·과목·선택과목 점수를 모아 통계 계산
    void loadStats() {
        final Score my = scores.get(subject);
        final String statSubject = subject;

        // 통계에 동의하지 않은 성적이면 통계를 보여주지 않음
        if (!my.isStatsIncluded()) {
            binding.examDetailStatsHidden.setText("통계에 동의하지 않아 평균과 상위 %를 볼 수 없어요");
            return;
        }
        binding.examDetailStatsHidden.setText("응시자가 10명 이상 모이면 평균과 상위 %를 보여드려요");

        FirebaseFirestore.getInstance()
                .collection(FirestorePaths.SCORES)
                .whereEqualTo("examId", examId)
                .whereEqualTo("subject", subject)
                .get()
                .addOnSuccessListener(new OnSuccessListener<QuerySnapshot>() {
                    @Override
                    public void onSuccess(QuerySnapshot result) {
                        if (!statSubject.equals(subject)) return; // 그사이 다른 과목을 눌렀으면 무시

                        int count = 0;
                        int sum = 0;
                        int higher = 0;
                        wrongCount.clear();
                        for (DocumentSnapshot doc : result.getDocuments()) {
                            Score s = doc.toObject(Score.class);
                            if (!s.isStatsIncluded()) continue;
                            if (!sameElective(s.getElective(), my.getElective())) continue;

                            count++;
                            sum += s.getRawScore();
                            if (s.getRawScore() > my.getRawScore()) higher++;
                            if (s.getWrongNumbers() != null) {
                                for (int n : s.getWrongNumbers()) {
                                    Integer c = wrongCount.get(n);
                                    if (c == null) c = 0;
                                    wrongCount.put(n, c + 1);
                                }
                            }
                        }
                        people = count;
                        // 통계에 동의 안 한 내 점수는 count에 없으니, 등수를 매길 땐 나를 한 명 더해서 계산
                        rankTotal = count;
                        if (!my.isStatsIncluded()) rankTotal = count + 1;
                        showStats(sum, higher);
                    }
                });
    }

    // 선택과목이 같은지 (영어·탐구처럼 둘 다 없으면 같음)
    boolean sameElective(String a, String b) {
        if (a == null) return b == null;
        return a.equals(b);
    }

    // 10명 이상이면 평균·상위·응시자 표시, 아니면 안내 문구
    void showStats(int sum, int higher) {
        if (people >= 10) {
            binding.examDetailAverage.setText(String.format("%.1f점", (double) sum / people));
            binding.examDetailTopPercent.setText((higher + 1) * 100 / rankTotal + "%");
            binding.examDetailPeople.setText(people + "명");
            binding.examDetailStats.setVisibility(View.VISIBLE);
            binding.examDetailStatsHidden.setVisibility(View.GONE);
        } else {
            binding.examDetailStats.setVisibility(View.GONE);
            binding.examDetailStatsHidden.setVisibility(View.VISIBLE);
        }
        if (binding.examDetailQuestionRecycler.getAdapter() != null) {
            binding.examDetailQuestionRecycler.getAdapter().notifyDataSetChanged(); // 오답률 다시 그리기
        }
    }

    // 고른 과목의 문항 목록 보여주기
    void showQuestions() {
        List<Integer> wrong = scores.get(subject).getWrongNumbers();
        numbers.clear();

        if (showAll) {
            int count = exam.getQuestionCounts().get(subject);
            for (int i = 1; i <= count; i++) numbers.add(i);
            binding.examDetailListTitle.setText("전체 문항 " + count + "개");
        } else {
            numbers.addAll(wrong);
            Collections.sort(numbers); // 누른 순서대로 저장돼 있어서 번호순으로
            binding.examDetailListTitle.setText("틀린 문항 " + wrong.size() + "개");
        }

        if (numbers.size() == 0) {
            binding.examDetailQuestionRecycler.setVisibility(View.GONE);
            binding.examDetailEmpty.setVisibility(View.VISIBLE);
        } else {
            binding.examDetailQuestionRecycler.setVisibility(View.VISIBLE);
            binding.examDetailEmpty.setVisibility(View.GONE);
        }
        binding.examDetailQuestionRecycler.setAdapter(new NumberAdapter());
    }

    class SubjectViewHolder extends RecyclerView.ViewHolder {
        ItemExamInputChipBinding chipBinding;

        public SubjectViewHolder(@NonNull ItemExamInputChipBinding chipBinding) {
            super(chipBinding.getRoot());
            this.chipBinding = chipBinding;
        }

        private void bind(String name) {
            chipBinding.chip.setText(name);
            chipBinding.chip.setChecked(name.equals(subject));
            chipBinding.chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectSubject(name);
                }
            });
        }
    }

    class SubjectAdapter extends RecyclerView.Adapter<SubjectViewHolder> {
        @NonNull
        @Override
        public SubjectViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemExamInputChipBinding chipBinding = ItemExamInputChipBinding.inflate(getLayoutInflater(), parent, false);
            return new SubjectViewHolder(chipBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull SubjectViewHolder holder, int position) {
            holder.bind(subjects.get(position));
        }

        @Override
        public int getItemCount() {
            return subjects.size();
        }
    }

    class NumberViewHolder extends RecyclerView.ViewHolder {
        ItemDetailNumberBinding itemBinding;

        public NumberViewHolder(@NonNull ItemDetailNumberBinding itemBinding) {
            super(itemBinding.getRoot());
            this.itemBinding = itemBinding;
        }

        private void bind(int number) {
            itemBinding.questionNumber.setText(String.valueOf(number));
            itemBinding.questionTitle.setText(number + "번 문항");
            if (people >= 10) {
                Integer c = wrongCount.get(number);
                if (c == null) c = 0;
                itemBinding.questionRate.setText("오답률 " + (c * 100 / people) + "%");
            } else {
                itemBinding.questionRate.setText("오답률 -");
            }
            Boolean done = doneMap.get(subject + "_" + number);
            if (done != null && done) {
                itemBinding.questionStatus.setText("정리 완료");
                itemBinding.questionStatus.setBackgroundResource(R.drawable.bg_badge_education);
                itemBinding.questionStatus.setTextColor(ContextCompat.getColor(ExamDetailActivity.this, R.color.badge_education_text));
            } else {
                itemBinding.questionStatus.setText("미정리");
                itemBinding.questionStatus.setBackgroundResource(R.drawable.bg_badge_muted);
                itemBinding.questionStatus.setTextColor(ContextCompat.getColor(ExamDetailActivity.this, R.color.text_sub));
            }

            // 문항 누르기 → 문항 상세 (재한 QuestionDetailFragment)
            itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (getSupportFragmentManager().findFragmentByTag(QuestionDetailFragment.TAG) != null) return;
                    QuestionDetailFragment.forQuestion(examId, subject, scores.get(subject).getElective(), number)
                            .show(getSupportFragmentManager(), QuestionDetailFragment.TAG);
                }
            });

            // 틀린 문항은 빨간 번호, 맞은 문항은 회색 번호
            if (scores.get(subject).getWrongNumbers().contains(number)) {
                itemBinding.questionNumber.setBackgroundResource(R.drawable.bg_badge_error);
                itemBinding.questionNumber.setTextColor(ContextCompat.getColor(ExamDetailActivity.this, R.color.error));
                itemBinding.questionStatus.setVisibility(View.VISIBLE);
            } else {
                itemBinding.questionNumber.setBackgroundResource(R.drawable.bg_badge_muted);
                itemBinding.questionNumber.setTextColor(ContextCompat.getColor(ExamDetailActivity.this, R.color.text_sub));
                itemBinding.questionStatus.setVisibility(View.GONE);
            }
        }
    }

    class NumberAdapter extends RecyclerView.Adapter<NumberViewHolder> {
        @NonNull
        @Override
        public NumberViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemDetailNumberBinding itemBinding = ItemDetailNumberBinding.inflate(getLayoutInflater(), parent, false);
            return new NumberViewHolder(itemBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull NumberViewHolder holder, int position) {
            holder.bind(numbers.get(position));
        }

        @Override
        public int getItemCount() {
            return numbers.size();
        }
    }
}
