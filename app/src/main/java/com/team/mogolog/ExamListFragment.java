package com.team.mogolog;

import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.WriteBatch;
import com.team.mogolog.databinding.FragmentExamListBinding;
import com.team.mogolog.databinding.ItemExamCardBinding;
import com.team.mogolog.model.Exam;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Note;
import com.team.mogolog.model.Score;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// 시험 기록 탭 (A5): 내가 성적을 넣은 시험 목록
public class ExamListFragment extends Fragment {

    private FragmentExamListBinding binding;
    private List<Exam> myExams = new ArrayList<>(); // 성적을 넣은 시험
    private Map<String, String> scoreText = new HashMap<>(); // 시험별 "국어 92 · 수학 84"
    private Map<String, String> takenDates = new HashMap<>(); // 시험별 응시일
    private String selectedType = null; // null이면 전체

    public ExamListFragment() {
        super(R.layout.fragment_exam_list);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        binding = FragmentExamListBinding.bind(view);

        // + 버튼 → 시험 고르기
        binding.examListAdd.setOnClickListener(v ->
                startActivity(new Intent(requireActivity(), ExamPickActivity.class)));

        binding.examListRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));

        // 필터 버튼
        binding.examListFilterAll.setOnClickListener(v -> selectFilter(v, null));
        binding.examListFilterKice.setOnClickListener(v -> selectFilter(v, "평가원"));
        binding.examListFilterEdu.setOnClickListener(v -> selectFilter(v, "교육청"));
        binding.examListFilterPrivate.setOnClickListener(v -> selectFilter(v, "사설"));
        binding.examListFilterAll.setSelected(true);
    }

    // 탭이 보일 때마다 새로 불러오기 (성적 저장 후 돌아왔을 때 반영)
    @Override
    public void onResume() {
        super.onResume();
        loadMyScores();
    }

    // 내 성적을 불러와 시험별 점수 글자 만들기
    private void loadMyScores() {
        FirebaseFirestore.getInstance()
                .collection(FirestorePaths.SCORES)
                .whereEqualTo("uid", FirebaseAuth.getInstance().getUid())
                .get()
                .addOnSuccessListener(result -> {
                    scoreText.clear();
                    takenDates.clear();

                    // 국어, 수학, 영어, 한국사, 탐구 순서로 정렬
                    List<Score> scores = new ArrayList<>();
                    for (DocumentSnapshot doc : result.getDocuments()) {
                        scores.add(doc.toObject(Score.class));
                    }
                    Collections.sort(scores, new Comparator<Score>() {
                        @Override
                        public int compare(Score a, Score b) {
                            return subjectOrder(a.getSubject()) - subjectOrder(b.getSubject());
                        }
                    });

                    for (Score score : scores) {
                        String examId = score.getExamId();
                        if (score.getTakenDate() != null) {
                            takenDates.put(examId, score.getTakenDate());
                        }
                        String text = score.getSubject() + " " + score.getRawScore();
                        if (scoreText.get(examId) == null) {
                            scoreText.put(examId, text);
                        } else {
                            scoreText.put(examId, scoreText.get(examId) + " · " + text);
                        }
                    }
                    loadExams();
                });
    }

    // 시험 목록을 불러와 성적 있는 시험만 남기기
    private void loadExams() {
        FirebaseFirestore.getInstance()
                .collection(FirestorePaths.EXAMS)
                .orderBy("date", Query.Direction.DESCENDING)
                .get()
                .addOnSuccessListener(result -> {
                    myExams.clear();
                    for (DocumentSnapshot doc : result.getDocuments()) {
                        Exam exam = doc.toObject(Exam.class);
                        if (scoreText.containsKey(exam.getId())) {
                            myExams.add(exam);
                        }
                    }

                    // 응시일 최신순 (응시일이 없으면 시행일)
                    Collections.sort(myExams, new Comparator<Exam>() {
                        @Override
                        public int compare(Exam a, Exam b) {
                            return dayOf(b).compareTo(dayOf(a));
                        }
                    });
                    showExams();
                });
    }

    // 응시일 (없으면 시행일)
    private String dayOf(Exam exam) {
        String day = takenDates.get(exam.getId());
        if (day == null) {
            day = exam.getDate();
        }
        return day;
    }

    // 과목 순서 (탐구는 맨 뒤)
    private int subjectOrder(String subject) {
        if ("국어".equals(subject)) return 0;
        if ("수학".equals(subject)) return 1;
        if ("영어".equals(subject)) return 2;
        if ("한국사".equals(subject)) return 3;
        return 4;
    }

    // 삭제 확인 창
    private void confirmDelete(Exam exam) {
        new AlertDialog.Builder(requireContext())
                .setTitle("시험 기록 삭제")
                .setMessage(exam.getName() + "의 내 성적과 오답 노트를 모두 삭제할까요?\n삭제하면 되돌릴 수 없어요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("삭제", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        deleteScores(exam);
                    }
                })
                .show();
    }

    // 1. 이 시험의 내 성적 지우기
    private void deleteScores(Exam exam) {
        String uid = FirebaseAuth.getInstance().getUid();
        FirebaseFirestore db = FirebaseFirestore.getInstance();
        WriteBatch batch = db.batch();
        // 이 시험에서 고른 선택과목도 같이 지우기 (다시 추가할 때 예전 선택이 안 나오게)
        batch.delete(db.collection(FirestorePaths.SELECTIONS).document(uid + "_" + exam.getId()));
        Set<String> noteIds = new HashSet<>(); // 폰에 남은 임시 메모도 지울 문항들

        // 시험의 모든 문항
        if (exam.getQuestionCounts() != null) {
            for (String subject : exam.getQuestionCounts().keySet()) {
                int count = exam.getQuestionCounts().get(subject);
                for (int number = 1; number <= count; number++) {
                    noteIds.add(Note.makeId(uid, exam.getId(), subject, number));
                }
            }
        }

        db.collection(FirestorePaths.SCORES)
                .whereEqualTo("uid", uid)
                .whereEqualTo("examId", exam.getId())
                .get()
                .addOnSuccessListener(new OnSuccessListener<QuerySnapshot>() {
                    @Override
                    public void onSuccess(QuerySnapshot result) {
                        for (DocumentSnapshot doc : result.getDocuments()) {
                            Score score = doc.toObject(Score.class);
                            if (score.getWrongNumbers() != null) {
                                for (int number : score.getWrongNumbers()) {
                                    noteIds.add(Note.makeId(uid, exam.getId(), score.getSubject(), number));
                                }
                            }
                            batch.delete(doc.getReference());
                        }
                        deleteNotes(exam, batch, noteIds);
                    }
                });
    }

    // 2. 이 시험의 오답 노트 지우기
    private void deleteNotes(Exam exam, WriteBatch batch, Set<String> noteIds) {
        String uid = FirebaseAuth.getInstance().getUid();
        FirebaseFirestore.getInstance()
                .collection(FirestorePaths.NOTES)
                .whereEqualTo("uid", uid)
                .whereEqualTo("examId", exam.getId())
                .get()
                .addOnSuccessListener(new OnSuccessListener<QuerySnapshot>() {
                    @Override
                    public void onSuccess(QuerySnapshot result) {
                        for (DocumentSnapshot doc : result.getDocuments()) {
                            noteIds.add(doc.getId());
                            batch.delete(doc.getReference());
                        }
                        commitDelete(uid, batch, noteIds);
                    }
                });
    }

    // 3. 한 번에 지우고 목록 새로고침
    private void commitDelete(String uid, WriteBatch batch, Set<String> noteIds) {
        batch.commit().addOnCompleteListener(new OnCompleteListener<Void>() {
            @Override
            public void onComplete(@NonNull Task<Void> task) {
                if (!isAdded()) return;
                if (task.isSuccessful()) {
                    new ReviewDrafts(requireContext(), uid).clearDeletedQuestions(noteIds);
                    loadMyScores();
                    Toast.makeText(requireContext(), "시험 기록을 삭제했어요", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(requireContext(), "삭제하지 못했어요. 인터넷 연결을 확인해 주세요", Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    // 고른 종류만 보여주기
    private void showExams() {
        List<Exam> result = new ArrayList<>();
        for (Exam exam : myExams) {
            if (selectedType == null || selectedType.equals(exam.getType())) {
                result.add(exam);
            }
        }

        if (result.isEmpty()) {
            binding.examListRecycler.setVisibility(View.GONE);
            binding.examListEmpty.setVisibility(View.VISIBLE);
            if (!myExams.isEmpty()) {
                binding.examListEmpty.setText("해당하는 시험이 없어요.");
            }
        } else {
            binding.examListEmpty.setVisibility(View.GONE);
            binding.examListRecycler.setVisibility(View.VISIBLE);
        }
        binding.examListRecycler.setAdapter(new ExamAdapter(result));
    }

    // 필터 버튼
    private void selectFilter(View button, String type) {
        binding.examListFilterAll.setSelected(false);
        binding.examListFilterKice.setSelected(false);
        binding.examListFilterEdu.setSelected(false);
        binding.examListFilterPrivate.setSelected(false);
        button.setSelected(true);

        selectedType = type;
        showExams();
    }

    class ExamViewHolder extends RecyclerView.ViewHolder {
        ItemExamCardBinding cardBinding;

        public ExamViewHolder(@NonNull ItemExamCardBinding cardBinding) {
            super(cardBinding.getRoot());
            this.cardBinding = cardBinding;
        }

        public void bind(Exam exam) {
            cardBinding.examCardName.setText(exam.getName());
            cardBinding.examCardDelete.setVisibility(View.VISIBLE);
            // 삭제 버튼
            cardBinding.examCardDelete.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDelete(exam);
                }
            });

            cardBinding.examCardType.setText(exam.getType());
            if ("교육청".equals(exam.getType())) {
                cardBinding.examCardType.setBackgroundResource(R.drawable.bg_badge_education);
                cardBinding.examCardType.setTextColor(ContextCompat.getColor(requireContext(), R.color.badge_education_text));
            } else if ("사설".equals(exam.getType())) {
                cardBinding.examCardType.setBackgroundResource(R.drawable.bg_badge_private);
                cardBinding.examCardType.setTextColor(ContextCompat.getColor(requireContext(), R.color.badge_private_text));
            } else {
                cardBinding.examCardType.setBackgroundResource(R.drawable.bg_badge_kice);
                cardBinding.examCardType.setTextColor(ContextCompat.getColor(requireContext(), R.color.badge_kice_text));
            }

            // 날짜 대신 과목별 점수
            cardBinding.examCardDetail.setText(scoreText.get(exam.getId()));

            // 카드 누르기 → 시험 상세
            itemView.setOnClickListener(v -> {
                Intent intent = new Intent(requireContext(), ExamDetailActivity.class);
                intent.putExtra(FirestorePaths.EXTRA_EXAM_ID, exam.getId());
                startActivity(intent);
            });
        }
    }

    class ExamAdapter extends RecyclerView.Adapter<ExamViewHolder> {
        List<Exam> list;

        public ExamAdapter(List<Exam> list) {
            this.list = list;
        }

        @NonNull
        @Override
        public ExamViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ItemExamCardBinding cardBinding = ItemExamCardBinding.inflate(getLayoutInflater(), parent, false);
            return new ExamViewHolder(cardBinding);
        }

        @Override
        public void onBindViewHolder(@NonNull ExamViewHolder holder, int position) {
            holder.bind(list.get(position));
        }

        @Override
        public int getItemCount() {
            return list.size();
        }
    }
}
