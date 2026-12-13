package com.team.mogolog;

import android.content.Intent;
import com.google.firebase.auth.FirebaseAuth;

import android.os.Bundle;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.team.mogolog.model.Exam;
import com.team.mogolog.model.Score;
import com.team.mogolog.model.Subjects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class HomeFragment extends Fragment {

    public HomeFragment() {
        super(R.layout.fragment_home);
    }

    @Override
    public void onResume() {
        super.onResume();
        // MainActivity reuses tab fragments. Returning from score entry or another tab
        // must read the current account's latest records rather than the first load.
        new ViewModelProvider(this).get(HomeDataModel.class).reload();
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        view.findViewById(R.id.buttonLogout)
                .setOnClickListener(button -> {
                    ExamReminder.disable(requireContext());
                    FirebaseAuth.getInstance().signOut();

                    Intent intent = new Intent(
                            requireContext(),
                            LoginActivity.class
                    );

                    intent.addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK
                                    | Intent.FLAG_ACTIVITY_CLEAR_TASK
                    );

                    startActivity(intent);
                    requireActivity().finish();
                });
        HomeDataModel model = new ViewModelProvider(this).get(HomeDataModel.class);
        RadioGroup subjects = view.findViewById(R.id.home_trend_subjects);
        subjects.setOnCheckedChangeListener((group, id) -> showTrend(view, model.current(), id));
        view.findViewById(R.id.home_review_action).setOnClickListener(button -> {
            if (!getChildFragmentManager().isStateSaved()
                    && getChildFragmentManager().findFragmentByTag(HomeReviewDialog.TAG) == null) {
                new HomeReviewDialog().showNow(getChildFragmentManager(), HomeReviewDialog.TAG);
            }
        });
        view.findViewById(R.id.home_data_retry).setOnClickListener(button -> model.reload());
        view.findViewById(R.id.home_demo_action).setOnClickListener(button -> model.toggleDemo());
        view.findViewById(R.id.home_notifications).setEnabled(true);
        view.findViewById(R.id.home_notifications).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), ExamReminderActivity.class)));

        model.data().observe(getViewLifecycleOwner(), data -> {
            showNextExam(view, data);
            showRecentExam(view, data);
            showReviewProgress(view, data);
            showTrend(view, data, subjects.getCheckedRadioButtonId());
            showDataStatus(view, model, data);
        });
    }

    private void showNextExam(View view, HomeData data) {
        long today = HomeData.today();
        Exam exam = data.nextExam(today);
        TextView badge = view.findViewById(R.id.home_next_exam_badge);
        TextView dayCount = view.findViewById(R.id.home_next_exam_day_count);
        TextView name = view.findViewById(R.id.home_next_exam_name);
        if (exam == null) {
            int message = data.loading ? R.string.value_placeholder
                    : data.examsAvailable ? R.string.home_no_next_exam : R.string.home_exam_load_issue;
            name.setText(message);
            badge.setVisibility(View.INVISIBLE);
            dayCount.setText(R.string.value_placeholder);
            return;
        }
        name.setText(exam.getName() == null ? exam.getId() : exam.getName());
        badge.setText(exam.getType());
        badge.setVisibility(exam.getType() == null ? View.INVISIBLE : View.VISIBLE);
        long days = HomeData.dayNumber(exam.getDate()) - today;
        dayCount.setText(days == 0 ? getString(R.string.home_exam_dday_today)
                : getString(R.string.home_exam_days, days));
    }

    private void showRecentExam(View view, HomeData data) {
        List<Score> dated = data.datedScores(null);
        TextView name = view.findViewById(R.id.home_recent_exam_name);
        Exam exam = dated.isEmpty() ? null : data.exam(dated.get(dated.size() - 1).getExamId());
        Map<String, Score> recent = new HashMap<>();
        if (exam == null) {
            name.setText(data.scoresAvailable && data.examsAvailable
                    ? R.string.home_no_recent_exam : R.string.value_placeholder);
        } else {
            name.setText(exam.getName() == null ? exam.getId() : exam.getName());
            for (Score score : dated) {
                if (exam.getId().equals(score.getExamId())) {
                    recent.put(score.getSubject(), score);
                }
            }
        }
        setScore(view, R.id.home_korean_score, recent.get(Subjects.COMMON[0]));
        setScore(view, R.id.home_math_score, recent.get(Subjects.COMMON[1]));
        setScore(view, R.id.home_english_score, recent.get(Subjects.COMMON[2]));

        // 탐구 과목 최대 2개 (시험 과목 순서 → 사탐 → 과탐 순으로 찾기)
        List<Score> inquiries = new ArrayList<>();
        List<String> order = new ArrayList<>();
        if (exam != null && exam.getSubjects() != null) order.addAll(exam.getSubjects());
        order.addAll(java.util.Arrays.asList(Subjects.SOCIAL_INQUIRY));
        order.addAll(java.util.Arrays.asList(Subjects.SCIENCE_INQUIRY));
        for (String subject : order) {
            if (inquiries.size() >= 2) break;
            if (java.util.Arrays.asList(Subjects.COMMON).contains(subject)) continue;
            Score score = recent.get(subject);
            if (score != null && !inquiries.contains(score)) inquiries.add(score);
        }

        Score inquiry = inquiries.size() >= 1 ? inquiries.get(0) : null;
        TextView inquiryLabel = view.findViewById(R.id.home_inquiry_subject);
        inquiryLabel.setText(inquiry == null ? getString(R.string.subject_inquiry_label) : inquiry.getSubject());
        setScore(view, R.id.home_inquiry_score, inquiry);

        Score inquiry2 = inquiries.size() >= 2 ? inquiries.get(1) : null;
        TextView inquiry2Label = view.findViewById(R.id.home_inquiry2_subject);
        TextView inquiry2Score = view.findViewById(R.id.home_inquiry2_score);
        if (inquiry2 == null) {
            inquiry2Label.setVisibility(View.GONE);
            inquiry2Score.setVisibility(View.GONE);
        } else {
            inquiry2Label.setText(inquiry2.getSubject());
            setScore(view, R.id.home_inquiry2_score, inquiry2);
            inquiry2Label.setVisibility(View.VISIBLE);
            inquiry2Score.setVisibility(View.VISIBLE);
        }
    }

    private void setScore(View view, int viewId, Score score) {
        TextView value = view.findViewById(viewId);
        value.setText(score == null ? getString(R.string.value_placeholder)
                : String.valueOf(score.getRawScore()));
    }

    private void showReviewProgress(View view, HomeData data) {
        TextView count = view.findViewById(R.id.home_unreviewed_count);
        TextView percent = view.findViewById(R.id.home_review_progress_value);
        ProgressBar progress = view.findViewById(R.id.home_review_progress);
        if (!data.scoresAvailable || !data.notesAvailable) {
            count.setText(R.string.value_placeholder);
            percent.setText(R.string.value_placeholder);
            progress.setProgress(0);
            return;
        }
        ReviewDrafts drafts = new ReviewDrafts(requireContext(), data.owner);
        List<HomeData.ReviewItem> items = data.reviewItems(drafts::done);
        int pending = 0;
        for (HomeData.ReviewItem item : items) {
            if (!item.done) {
                pending++;
            }
        }
        int completion = items.isEmpty() ? 0
                : Math.round(100f * (items.size() - pending) / items.size());
        count.setText(getString(R.string.home_review_count, pending));
        percent.setText(getString(R.string.home_review_percent, completion));
        progress.setProgress(completion);
    }

    private void showTrend(View view, HomeData data, int selection) {
        String subject = Subjects.COMMON[1];
        if (selection == R.id.home_trend_korean) {
            subject = Subjects.COMMON[0];
        } else if (selection == R.id.home_trend_english) {
            subject = Subjects.COMMON[2];
        }
        List<ScoreTrendView.Point> trend = new ArrayList<>();
        for (Score score : data.datedScores(subject)) {
            Exam exam = data.exam(score.getExamId());
            // 앞에 연도 두 자리 붙이기 (예: 26 6모)
            String label = exam.getDate().substring(2, 4) + " " + shortLabel(exam);
            trend.add(new ScoreTrendView.Point(label, score.getRawScore()));
        }
        ScoreTrendView chart = view.findViewById(R.id.home_score_trend_chart);
        chart.setPoints(trend);
    }

    // 그래프 아래 시험 줄임말 (예: 6모, 9모, 수능, 10월 학평, 시대 1회, 대성 10월)
    static String shortLabel(Exam exam) {
        int month = Integer.parseInt(exam.getDate().substring(5, 7));
        if ("평가원".equals(exam.getType())) {
            if (month == 11) return "수능";
            return month + "모";
        }
        if ("교육청".equals(exam.getType())) {
            return month + "월 학평";
        }
        // 사설: 출제처 앞 두 글자 + 회차(이름에 "N회"가 있으면) 또는 시행 월
        String provider = exam.getProvider();
        if (provider == null || provider.isEmpty()) return exam.getName();
        String head = provider;
        if (provider.length() > 2) head = provider.substring(0, 2);
        java.util.regex.Matcher round = java.util.regex.Pattern.compile("(\\d+)회").matcher(exam.getName());
        if (round.find()) return head + " " + round.group(1) + "회";
        return head + " " + month + "월";
    }

    private void showDataStatus(View view, HomeDataModel model, HomeData data) {
        int message = 0;
        boolean failed = !data.loading && (!data.examsAvailable
                || (data.owner != null && (!data.scoresAvailable || !data.notesAvailable)));
        if (model.isDemo()) {
            message = R.string.home_demo_active;
        } else if (data.loading) {
            message = R.string.home_loading;
        } else if (data.owner == null) {
            message = R.string.home_login_needed;
        } else if (failed) {
            message = R.string.home_load_issue;
        }
        TextView status = view.findViewById(R.id.home_data_status);
        status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) {
            status.setText(message);
        }
        // 다시 불러오기·예시 데이터 버튼은 시연·실사용에서 숨김 (홈 탭에 올 때마다 자동으로 다시 불러옴)
        view.findViewById(R.id.home_data_retry).setVisibility(View.GONE);
        TextView demo = view.findViewById(R.id.home_demo_action);
        demo.setVisibility(View.GONE);
        demo.setText(model.isDemo() ? R.string.home_demo_disable : R.string.home_demo_enable);
    }
}
