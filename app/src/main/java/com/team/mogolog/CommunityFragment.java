package com.team.mogolog;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.view.inputmethod.EditorInfo;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import androidx.core.content.ContextCompat;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.team.mogolog.model.Exam;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Subjects;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class CommunityFragment extends Fragment {
    static final String REQUEST_QUESTION = "community_question";
    private static final String STATE_SELECTION = "community_selection";

    private CommunityPostsController postsController;
    private CommunityChatController chatController;
    private boolean chatSelected, communityActive;

    private TextView scopeSummary;
    private View scopePanel;
    private EditText numberSearch;
    private ChipGroup questionChips;
    private HorizontalScrollView questionStrip;
    private Spinner spinnerExam;
    private Spinner spinnerSubject;
    private Spinner spinnerElective;
    private Spinner spinnerQuestion;

    private View layoutElective;
    private TextView textSelection;
    private TextView textStatus;
    private ProgressBar progress;
    private Button buttonReload;

    private final List<Exam> exams = new ArrayList<>();
    private final List<String> subjects = new ArrayList<>();

    // null은 공통 문항을 뜻한다.
    private final List<String> electives = new ArrayList<>();

    // 0은 전체 문항을 뜻한다.
    private final List<Integer> questionNumbers = new ArrayList<>();

    private Exam selectedExam;
    private String selectedSubject;
    private String selectedElective;
    private int selectedQuestionNumber;

    private boolean loading = false;
    private long loadVersion = 0;
    private boolean examsLoaded;
    private boolean applyingSelection;
    private CommunitySelection pendingSelection;

    public CommunityFragment() {
        super(R.layout.fragment_community);
    }

    @Override
    public void onViewCreated(
            @NonNull View view,
            @Nullable Bundle savedInstanceState) {

        super.onViewCreated(view, savedInstanceState);

        spinnerExam = view.findViewById(R.id.spinnerCommunityExam);
        spinnerSubject = view.findViewById(R.id.spinnerCommunitySubject);
        spinnerElective = view.findViewById(R.id.spinnerCommunityElective);
        spinnerQuestion = view.findViewById(R.id.spinnerCommunityQuestion);

        layoutElective =
                view.findViewById(R.id.layoutCommunityElective);

        textSelection =
                view.findViewById(R.id.textCommunitySelection);

        textStatus =
                view.findViewById(R.id.textCommunityStatus);

        progress =
                view.findViewById(R.id.progressCommunity);

        buttonReload =
                view.findViewById(R.id.buttonCommunityReload);

        postsController = new CommunityPostsController(view);
        chatController = new CommunityChatController(view);
        if (savedInstanceState != null) chatSelected = savedInstanceState.getBoolean("chatSelected", false);
        view.findViewById(R.id.communityTabQuestions).setOnClickListener(v -> switchCommunityTab(false));
        view.findViewById(R.id.communityTabChat).setOnClickListener(v -> switchCommunityTab(true));
        numberSearch = view.findViewById(R.id.communityNumberSearch);
        view.findViewById(R.id.communitySearchSubmit).setOnClickListener(v -> searchNumber());
        numberSearch.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            searchNumber();
            return true;
        });
        view.findViewById(R.id.communityMyQuestions).setOnClickListener(v -> {
            if (getChildFragmentManager().findFragmentByTag("my_questions") == null) {
                new MyQuestionsDialog().showNow(getChildFragmentManager(), "my_questions");
            }
        });

        if (savedInstanceState != null && pendingSelection == null) {
            pendingSelection = CommunitySelection.fromBundle(savedInstanceState.getBundle(STATE_SELECTION));
        }
        getParentFragmentManager().setFragmentResultListener(REQUEST_QUESTION,
                getViewLifecycleOwner(), (key, result) -> {
                    CommunitySelection requested = CommunitySelection.fromBundle(result);
                    if (requested == null) return;
                    switchCommunityTab(false);
                    pendingSelection = requested;
                    if (examsLoaded && !loading) applyPendingSelection();
                });

        setSelectionListener(spinnerExam, position -> {
            if (loading || position >= exams.size()) {
                return;
            }

            Exam exam = exams.get(position);

            if (selectedExam == exam) {
                return;
            }

            selectExam(exam);
        });

        setSelectionListener(spinnerSubject, position -> {
            if (loading || position >= subjects.size()) {
                return;
            }

            String subject = subjects.get(position);

            if (subject.equals(selectedSubject)) {
                return;
            }

            selectedSubject = subject;
            rebuildElectives();
        });

        setSelectionListener(spinnerElective, position -> {
            if (loading || position >= electives.size()) {
                return;
            }

            String elective = electives.get(position);

            if (sameValue(elective, selectedElective)) {
                return;
            }

            selectedElective = elective;
            rebuildQuestions();
        });

        setSelectionListener(spinnerQuestion, position -> {
            if (loading || position >= questionNumbers.size()) {
                return;
            }

            int number = questionNumbers.get(position);
            if (selectedQuestionNumber == number) return;
            selectedQuestionNumber = number;
            showSelection();
        });

        buttonReload.setOnClickListener(v -> loadExams());

        scopeSummary = view.findViewById(R.id.communityScopeSummary);
        scopePanel = view.findViewById(R.id.communityScopePanel);
        questionChips = view.findViewById(R.id.communityQuestionChips);
        questionStrip = view.findViewById(R.id.communityQuestionStrip);
        scopeSummary.setOnClickListener(v -> {
            boolean opening = scopePanel.getVisibility() != View.VISIBLE;
            scopePanel.setVisibility(opening ? View.VISIBLE : View.GONE);
            scopeSummary.setContentDescription((chatSelected ? "시험" : "시험·과목")
                    + (opening ? " 선택 메뉴 닫기" : " 선택 메뉴 열기"));
        });
        view.findViewById(R.id.buttonCommunityScopeDone).setOnClickListener(v ->
                scopePanel.setVisibility(View.GONE));

        switchCommunityTab(chatSelected);
        loadExams();
    }

    private void searchNumber() {
        String text = numberSearch.getText().toString().trim();
        int number = text.isEmpty() ? 0 : Integer.parseInt(text);
        if (selectedSubject == null || getQuestionCount() == 0 || number > getQuestionCount()) {
            numberSearch.setError("선택한 시험·과목의 문항 번호를 입력해주세요.");
            return;
        }
        WindowInsetsControllerCompat keyboard = ViewCompat.getWindowInsetsController(numberSearch);
        if (keyboard != null) keyboard.hide(WindowInsetsCompat.Type.ime());
        if (questionNumbers.contains(number)) {
            selectNumber(number);
        } else if ((Subjects.COMMON[0].equals(selectedSubject) && number <= 34)
                || (Subjects.COMMON[1].equals(selectedSubject) && number <= 22)) {
            selectElectiveAndNumber(0, number);
        } else {
            String[] choices = electives.subList(1, electives.size()).toArray(new String[0]);
            new AlertDialog.Builder(requireContext()).setTitle(number + "번 선택과목")
                    .setItems(choices, (dialog, index) -> selectElectiveAndNumber(index + 1, number))
                    .show();
        }
    }

    private void selectElectiveAndNumber(int position, int number) {
        selectedElective = electives.get(position);
        spinnerElective.setSelection(position);
        applyingSelection = true;
        rebuildQuestions();
        applyingSelection = false;
        selectNumber(number);
    }

    private void selectNumber(int number) {
        selectedQuestionNumber = number;
        spinnerQuestion.setSelection(questionNumbers.indexOf(number));
        showSelection();
    }

    String examLabel(String id) {
        for (Exam exam : exams) {
            if (exam.getId().equals(id) && !safe(exam.getName()).isEmpty()) return exam.getName();
        }
        return safe(id);
    }

    private void loadExams() {
        final View requestView = getView();

        if (requestView == null) {
            return;
        }

        final long requestVersion = ++loadVersion;

        if (pendingSelection == null) pendingSelection = currentSelection();
        examsLoaded = false;

        postsController.clear();
        if (chatController != null) chatController.clear();
        questionChips.removeAllViews();
        scopeSummary.setText("시험을 불러오는 중입니다…");
        loading = true;

        selectedExam = null;
        selectedSubject = null;
        selectedElective = null;
        selectedQuestionNumber = 0;

        exams.clear();
        subjects.clear();
        electives.clear();
        questionNumbers.clear();

        setItems(spinnerExam, new ArrayList<>());
        setItems(spinnerSubject, new ArrayList<>());
        setItems(spinnerElective, new ArrayList<>());
        setItems(spinnerQuestion, new ArrayList<>());

        layoutElective.setVisibility(View.GONE);
        setSelectorsEnabled(false);

        buttonReload.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        textSelection.setText("시험을 불러오는 중입니다.");
        textStatus.setText("시험 목록을 불러오고 있습니다.");

        fetchExams()
                .addOnCompleteListener(task -> {
                    // 화면이 닫혔거나 새 요청이 시작됐으면 결과를 무시한다.
                    if (getView() != requestView
                            || requestVersion != loadVersion) {
                        return;
                    }

                    loading = false;
                    progress.setVisibility(View.GONE);
                    buttonReload.setEnabled(true);

                    if (!task.isSuccessful()) {
                        scopeSummary.setText("시험 목록 다시 불러오기");
                        scopePanel.setVisibility(View.VISIBLE);
                        textSelection.setText(
                                "시험 목록을 불러오지 못했습니다."
                        );

                        Exception exception = task.getException();

                        String detail = exception == null
                                ? "알 수 없는 오류"
                                : exception.getLocalizedMessage();

                        textStatus.setText(
                                "다시 불러오기를 눌러주세요.\n" + detail
                        );
                        return;
                    }

                    // 아직 치르지 않은 시험은 질문이 없으니 목록에서 뺀다.
                    String today = new SimpleDateFormat("yyyy-MM-dd", Locale.KOREA).format(new Date());
                    for (Exam exam : task.getResult()) {
                        if (safe(exam.getDate()).compareTo(today) <= 0) exams.add(exam);
                    }

                    // 날짜가 최신인 시험부터 표시한다.
                    exams.sort((first, second) -> {
                        int dateOrder = safe(second.getDate())
                                .compareTo(safe(first.getDate()));

                        if (dateOrder != 0) {
                            return dateOrder;
                        }

                        return safe(first.getId())
                                .compareTo(safe(second.getId()));
                    });

                    if (exams.isEmpty()) {
                        scopeSummary.setText("등록된 시험이 없습니다");
                        textSelection.setText("등록된 시험이 없습니다.");
                        textStatus.setText(
                                "Firestore의 exams에 시험을 등록해주세요."
                        );
                        return;
                    }

                    List<String> labels = new ArrayList<>();

                    for (Exam exam : exams) {
                        String name = exam.getName();

                        if (name == null || name.trim().isEmpty()) {
                            name = exam.getId();
                        }

                        labels.add(name);
                    }

                    setExamItems(labels);
                    spinnerExam.setEnabled(true);
                    examsLoaded = true;
                    if (pendingSelection != null) {
                        applyPendingSelection();
                    } else {
                        selectExam(exams.get(0));
                    }
                });
    }

    protected Task<List<Exam>> fetchExams() {
        return FirebaseFirestore.getInstance().collection(FirestorePaths.EXAMS).get()
                .continueWith(task -> {
                    if (!task.isSuccessful()) throw task.getException();
                    List<Exam> result = new ArrayList<>();
                    for (DocumentSnapshot document : task.getResult().getDocuments()) {
                        Exam exam = document.toObject(Exam.class);
                        if (exam != null) {
                            exam.setId(document.getId());
                            result.add(exam);
                        }
                    }
                    return result;
                });
    }

    private CommunitySelection currentSelection() {
        return selectedExam == null ? null : CommunitySelection.create(selectedExam.getId(),
                selectedSubject, selectedElective, selectedQuestionNumber);
    }

    private void applyPendingSelection() {
        CommunitySelection target = pendingSelection;
        if (target == null) return;
        Exam exam = null;
        for (Exam item : exams) {
            if (target.examId.equals(item.getId())) { exam = item; break; }
        }
        if (!target.matches(exam)) {
            // Keep the requested scope for retry. Never show an unrelated first exam instead.
            postsController.clear();
            if (chatController != null) chatController.clear();
            selectedExam = null;
            selectedSubject = null;
            selectedElective = null;
            selectedQuestionNumber = 0;
            setSelectorsEnabled(false);
            spinnerExam.setSelection(AdapterView.INVALID_POSITION);
            setItems(spinnerSubject, new ArrayList<>());
            setItems(spinnerElective, new ArrayList<>());
            setItems(spinnerQuestion, new ArrayList<>());
            scopeSummary.setText(R.string.community_target_unavailable);
            scopePanel.setVisibility(View.VISIBLE);
            questionChips.removeAllViews();
            textSelection.setText(R.string.community_target_unavailable);
            textStatus.setText(R.string.community_target_retry);
            return;
        }

        applyingSelection = true;
        selectExam(exam);
        spinnerExam.setSelection(exams.indexOf(exam));
        selectedSubject = target.subject;
        spinnerSubject.setSelection(subjects.indexOf(target.subject));
        rebuildElectives();
        selectedElective = target.elective;
        spinnerElective.setSelection(electives.indexOf(target.elective));
        rebuildQuestions();
        selectedQuestionNumber = target.questionNumber;
        spinnerQuestion.setSelection(questionNumbers.indexOf(target.questionNumber));
        applyingSelection = false;
        pendingSelection = null;
        setSelectorsEnabled(true);
        // Restore the per-selector availability computed by the rebuilding methods.
        spinnerElective.setEnabled(electives.size() > 1);
        spinnerQuestion.setEnabled(questionNumbers.size() > 1);
        showSelection();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean("chatSelected", chatSelected);
        super.onSaveInstanceState(outState);
        CommunitySelection selection = pendingSelection != null ? pendingSelection : currentSelection();
        if (selection != null) outState.putBundle(STATE_SELECTION, selection.toBundle());
    }

    private void selectExam(Exam exam) {
        selectedExam = exam;
        selectedSubject = null;
        selectedElective = null;
        selectedQuestionNumber = 0;

        subjects.clear();

        if (exam.getSubjects() != null) {
            for (String subject : exam.getSubjects()) {
                if (subject != null
                        && !subject.trim().isEmpty()
                        && !subjects.contains(subject)) {
                    subjects.add(subject);
                }
            }
        }

        setItems(spinnerSubject, subjects);
        spinnerSubject.setEnabled(!subjects.isEmpty());

        chatController.select(exam.getId(), subjects);
        if (subjects.isEmpty()) {
            postsController.clear();
            electives.clear();
            questionNumbers.clear();

            setItems(spinnerElective, new ArrayList<>());
            setItems(spinnerQuestion, new ArrayList<>());

            spinnerElective.setEnabled(false);
            spinnerQuestion.setEnabled(false);
            layoutElective.setVisibility(View.GONE);

            scopeSummary.setText(chatSelected ? examLabel(exam.getId()) + " · 전체 채팅  ▾" : "과목 정보가 없는 시험입니다");
            questionChips.removeAllViews();
            textSelection.setText("이 시험에는 과목 정보가 없습니다.");
            textStatus.setText(
                    "시험 데이터의 subjects를 확인해주세요."
            );
            return;
        }

        selectedSubject = subjects.get(0);
        rebuildElectives();
    }

    private void rebuildElectives() {
        electives.clear();

        List<String> labels = new ArrayList<>();

        electives.add(null);

        boolean korean = Subjects.COMMON[0].equals(selectedSubject);
        boolean math = Subjects.COMMON[1].equals(selectedSubject);

        if (korean || math) {
            labels.add("공통 문항");

            String[] values = korean
                    ? Subjects.KOREAN_ELECTIVES
                    : Subjects.MATH_ELECTIVES;

            for (String elective : values) {
                electives.add(elective);
                labels.add(elective);
            }

            layoutElective.setVisibility(chatSelected ? View.GONE : View.VISIBLE);
            spinnerElective.setEnabled(true);
        } else {
            labels.add("공통");
            layoutElective.setVisibility(View.GONE);
            spinnerElective.setEnabled(false);
        }

        selectedElective = null;

        setItems(spinnerElective, labels);
        rebuildQuestions();
    }

    private void rebuildQuestions() {
        questionNumbers.clear();

        List<String> labels = new ArrayList<>();

        questionNumbers.add(0);
        labels.add("전체 문항");

        int count = getQuestionCount();
        int start = 1;
        int end = count;

        /*
         * 현재 기획의 개편 전 수능 기준:
         * 국어 공통 1~34, 선택 35~45
         * 수학 공통 1~22, 선택 23~30
         */
        if (Subjects.COMMON[0].equals(selectedSubject)) {
            if (selectedElective == null) {
                end = Math.min(count, 34);
            } else {
                start = 35;
            }
        } else if (Subjects.COMMON[1].equals(selectedSubject)) {
            if (selectedElective == null) {
                end = Math.min(count, 22);
            } else {
                start = 23;
            }
        }

        for (int number = start; number <= end; number++) {
            questionNumbers.add(number);
            labels.add(number + "번");
        }

        selectedQuestionNumber = 0;

        setItems(spinnerQuestion, labels);
        spinnerQuestion.setEnabled(end >= start && count > 0);

        showSelection();
    }

    private int getQuestionCount() {
        if (selectedExam == null || selectedSubject == null) {
            return 0;
        }

        Map<String, Integer> counts =
                selectedExam.getQuestionCounts();

        if (counts == null) {
            return 0;
        }

        Integer count = counts.get(selectedSubject);

        return count == null ? 0 : Math.max(0, count);
    }

    private void showSelection() {
        if (applyingSelection) return;
        if (selectedExam == null || selectedSubject == null) {
            return;
        }

        String examName = selectedExam.getName();

        if (examName == null || examName.trim().isEmpty()) {
            examName = selectedExam.getId();
        }

        StringBuilder summary = new StringBuilder();

        summary.append(examName);
        summary.append("\n");
        summary.append(selectedSubject);

        boolean hasElective =
                Subjects.COMMON[0].equals(selectedSubject)
                        || Subjects.COMMON[1].equals(selectedSubject);

        if (hasElective) {
            summary.append(" · ");
            summary.append(
                    selectedElective == null
                            ? "공통 문항"
                            : selectedElective
            );
        }

        summary.append(" · ");
        summary.append(
                selectedQuestionNumber == 0
                        ? "전체 문항"
                        : selectedQuestionNumber + "번"
        );

        textSelection.setText(summary.toString());
        String scope = examName + " · " + selectedSubject;
        if (hasElective) scope += "(" + (selectedElective == null ? "공통" : selectedElective) + ")";
        scopeSummary.setText(chatSelected ? examName + " · 전체 채팅  ▾" : scope + "  ▾");
        numberSearch.setText(selectedQuestionNumber == 0 ? "" : String.valueOf(selectedQuestionNumber));
        renderQuestionChips();

        if (getQuestionCount() <= 0) {
            postsController.clear();
            textStatus.setText(
                    "이 과목의 문항 수 정보가 없습니다.\n"
                            + "시험 데이터의 questionCounts를 확인해주세요."
            );
        } else {
            postsController.select(
                    selectedExam.getId(), examName, selectedSubject,
                    selectedElective, selectedQuestionNumber, questionNumbers
            );
        }
    }

    private void renderQuestionChips() {
        questionChips.setOnCheckedStateChangeListener(null);
        questionChips.removeAllViews();
        for (Integer number : questionNumbers) {
            Chip chip = new Chip(requireContext());
            chip.setId(View.generateViewId());
            chip.setText(number == 0 ? "전체" : number + "번");
            chip.setCheckable(true);
            chip.setChecked(number == selectedQuestionNumber);
            chip.setEnsureMinTouchTargetSize(true);
            chip.setChipMinHeight(32 * getResources().getDisplayMetrics().density);
            chip.setChipBackgroundColor(android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), number == selectedQuestionNumber
                            ? R.color.text_main : R.color.card)));
            chip.setTextColor(ContextCompat.getColor(requireContext(),
                    number == selectedQuestionNumber ? R.color.white : R.color.text_sub));
            chip.setChipStrokeWidth(getResources().getDisplayMetrics().density);
            chip.setChipStrokeColor(ContextCompat.getColorStateList(requireContext(), R.color.line));
            chip.setOnClickListener(v -> {
                if (number == selectedQuestionNumber) {
                    chip.setChecked(true);
                    return;
                }
                selectedQuestionNumber = number;
                spinnerQuestion.setSelection(questionNumbers.indexOf(number));
                showSelection();
            });
            questionChips.addView(chip);
        }
        // Keep a restored/deep-linked question visible without resetting ordinary scrolling.
        if (selectedQuestionNumber != 0) {
            final int number = selectedQuestionNumber;
            questionStrip.post(() -> {
                if (getView() == null || number != selectedQuestionNumber) return;
                int index = questionNumbers.indexOf(number);
                View chip = index >= 0 ? questionChips.getChildAt(index) : null;
                if (chip != null) questionStrip.smoothScrollTo(Math.max(0,
                        chip.getLeft() - questionStrip.getWidth() / 2 + chip.getWidth() / 2), 0);
            });
        }
    }

    private void setCommunityActive(boolean active) {
        communityActive = active;
        if (postsController != null) postsController.setActive(active && !chatSelected);
        if (chatController != null) chatController.setActive(active && chatSelected);
    }
    private void switchCommunityTab(boolean chat) {
        chatSelected = chat;
        View root = getView();
        if (root == null) return;
        for (int id : new int[]{R.id.communityQuestionStrip, R.id.communityPosts,
                R.id.textCommunityStatus, R.id.buttonCommunityWrite, R.id.communityMyQuestions,
                R.id.communitySearchBar, R.id.communitySubjectLabel, R.id.spinnerCommunitySubject})
            root.findViewById(id).setVisibility(chat ? View.GONE : View.VISIBLE);
        for (int id : new int[]{R.id.communityMessages, R.id.communityChatStatus, R.id.communityChatComposer})
            root.findViewById(id).setVisibility(chat ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.communityTabQuestions).setBackgroundResource(chat ? android.R.color.transparent : R.drawable.bg_card);
        root.findViewById(R.id.communityTabChat).setBackgroundResource(chat ? R.drawable.bg_card : android.R.color.transparent);
        layoutElective.setVisibility(!chat && electives.size() > 1 ? View.VISIBLE : View.GONE);
        if (selectedExam != null && selectedSubject != null) {
            showSelection();
        } else if (selectedExam != null) {
            scopeSummary.setText(chat ? examLabel(selectedExam.getId()) + " · 전체 채팅  ▾" : "과목 정보가 없는 시험입니다");
        }
        scopeSummary.setContentDescription(chat ? "시험 선택" : "시험·과목 선택");
        setCommunityActive(communityActive);
    }

    private void setSelectorsEnabled(boolean enabled) {
        spinnerExam.setEnabled(enabled);
        spinnerSubject.setEnabled(enabled);
        spinnerElective.setEnabled(enabled);
        spinnerQuestion.setEnabled(enabled);
    }

    // 시험 목록: 접혀 있을 땐 정식 이름 한 줄, 펼치면 "정식 이름 / 종류 배지 · 날짜" 두 줄
    private void setExamItems(List<String> names) {
        final List<Exam> shown = new ArrayList<>(exams);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
                requireContext(), android.R.layout.simple_spinner_item, new ArrayList<>(names)) {
            @NonNull
            @Override
            public View getDropDownView(int position, View convertView, @NonNull ViewGroup parent) {
                View row = convertView;
                if (row == null || row.findViewById(R.id.community_exam_name) == null) {
                    row = LayoutInflater.from(getContext()).inflate(R.layout.item_community_exam, parent, false);
                }
                Exam exam = shown.get(position);
                ((TextView) row.findViewById(R.id.community_exam_name)).setText(getItem(position));

                TextView type = row.findViewById(R.id.community_exam_type);
                type.setText(exam.getType());
                if ("교육청".equals(exam.getType())) {
                    type.setBackgroundResource(R.drawable.bg_badge_education);
                    type.setTextColor(ContextCompat.getColor(getContext(), R.color.badge_education_text));
                } else if ("사설".equals(exam.getType())) {
                    type.setBackgroundResource(R.drawable.bg_badge_private);
                    type.setTextColor(ContextCompat.getColor(getContext(), R.color.badge_private_text));
                } else {
                    type.setBackgroundResource(R.drawable.bg_badge_kice);
                    type.setTextColor(ContextCompat.getColor(getContext(), R.color.badge_kice_text));
                }

                ((TextView) row.findViewById(R.id.community_exam_date)).setText(ExamReminder.dayText(exam.getDate()));
                return row;
            }
        };
        spinnerExam.setAdapter(adapter);
    }

    private void setItems(Spinner spinner, List<String> labels) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                requireContext(),
                android.R.layout.simple_spinner_item,
                new ArrayList<>(labels)
        );

        adapter.setDropDownViewResource(
                android.R.layout.simple_spinner_dropdown_item
        );

        spinner.setAdapter(adapter);
    }

    private void setSelectionListener(
            Spinner spinner,
            SelectionAction action) {

        spinner.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(
                            AdapterView<?> parent,
                            View view,
                            int position,
                            long id) {

                        // Adapter callbacks can be queued before a programmatic scope change.
                        if (getView() != null && !loading && !applyingSelection
                                && spinner.isEnabled() && position >= 0
                                && position == spinner.getSelectedItemPosition()) {
                            action.onSelected(position);
                        }
                    }

                    @Override
                    public void onNothingSelected(
                            AdapterView<?> parent) {
                    }
                }
        );
    }

    private boolean sameValue(String first, String second) {
        return first == null
                ? second == null
                : first.equals(second);
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private interface SelectionAction {
        void onSelected(int position);
    }

    @Override
    public void onStart() {
        super.onStart();
        setCommunityActive(!isHidden());
    }

    @Override
    public void onStop() {
        setCommunityActive(false);
        super.onStop();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        setCommunityActive(!hidden && isResumed());
    }

    @Override
    public void onResume() {
        super.onResume();
        setCommunityActive(!isHidden());
    }

    @Override
    public void onDestroyView() {
        if (chatController != null) { chatController.destroy(); chatController = null; }
        if (postsController != null) {
            postsController.destroy();
            postsController = null;
        }
        loadVersion++;
        examsLoaded = false;

        spinnerExam.setOnItemSelectedListener(null);
        spinnerSubject.setOnItemSelectedListener(null);
        spinnerElective.setOnItemSelectedListener(null);
        spinnerQuestion.setOnItemSelectedListener(null);

        super.onDestroyView();
    }
}
