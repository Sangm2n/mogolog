package com.team.mogolog;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.firebase.auth.FirebaseAuth;
import com.team.mogolog.model.FirestorePaths;
import com.team.mogolog.model.Note;

public class QuestionDetailFragment extends DialogFragment {
    static final String TAG = "question_detail";
    private static final String OWNER = "owner";
    private static final String ELECTIVE = "elective";
    private static final String CAMERA_REQUEST_PENDING = "cameraRequestPending";
    private static final String CAPTURE_AFTER_PERMISSION = "captureAfterPermission";
    static final String CAMERA_PERMISSION_PREFS = "question_camera_permission";

    private HomeDataModel model;
    private QuestionNoteModel editor;
    private QuestionPhotoModel photos;
    private QuestionPhotoUploadModel uploads;
    private QuestionRemotePhotoModel remotePhotos;
    private Bitmap observedPhoto;
    private String owner;
    private String noteId;
    private boolean cameraRequestPending;
    private boolean captureAfterPermission;
    private AlertDialog permissionExplanation;

    private final ActivityResultLauncher<Uri> camera = registerForActivityResult(
            new ActivityResultContracts.TakePicture(), success -> photos.finishCapture(success));

    private final ActivityResultLauncher<String> cameraPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                cameraRequestPending = false;
                boolean capture = captureAfterPermission;
                captureAfterPermission = false;
                View view = getView();
                if (view != null) renderCameraPermission(view);
                if (granted && capture && isAdded() && canEdit()) launchCamera();
            });

    public QuestionDetailFragment() {
        super(R.layout.activity_question_detail);
    }

    static QuestionDetailFragment forItem(HomeData data, HomeData.ReviewItem item) {
        Bundle args = new Bundle();
        String examId = item.score.getExamId();
        args.putString(OWNER, data.owner);
        args.putString(FirestorePaths.EXTRA_EXAM_ID, examId);
        args.putString(FirestorePaths.EXTRA_SUBJECT, item.score.getSubject());
        args.putInt(FirestorePaths.EXTRA_QUESTION_NUMBER, item.number);
        args.putString(ELECTIVE, item.score.getElective());
        QuestionDetailFragment fragment = new QuestionDetailFragment();
        fragment.setArguments(args);
        return fragment;
    }

    // 홈 화면 없이 열기 (시험 상세에서 사용): 로그인한 사용자의 노트를 연다
    static QuestionDetailFragment forQuestion(String examId, String subject, String elective, int number) {
        Bundle args = new Bundle();
        args.putString(OWNER, FirebaseAuth.getInstance().getUid());
        args.putString(FirestorePaths.EXTRA_EXAM_ID, examId);
        args.putString(FirestorePaths.EXTRA_SUBJECT, subject);
        args.putInt(FirestorePaths.EXTRA_QUESTION_NUMBER, number);
        args.putString(ELECTIVE, elective);
        QuestionDetailFragment fragment = new QuestionDetailFragment();
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            cameraRequestPending = savedInstanceState.getBoolean(CAMERA_REQUEST_PENDING);
            captureAfterPermission = savedInstanceState.getBoolean(CAPTURE_AFTER_PERMISSION);
        }
        setStyle(STYLE_NO_FRAME, R.style.Theme_Mogolog);
        // 홈에서 열면 홈 데이터를 쓰고, 시험 상세에서 열면 홈 데이터 없이(null) 동작
        if (getParentFragment() != null) {
            model = new ViewModelProvider(requireParentFragment()).get(HomeDataModel.class);
        } else {
            model = null;
        }
        Bundle args = requireArguments();
        owner = args.getString(OWNER);
        noteId = Note.makeId(owner, args.getString(FirestorePaths.EXTRA_EXAM_ID),
                args.getString(FirestorePaths.EXTRA_SUBJECT),
                args.getInt(FirestorePaths.EXTRA_QUESTION_NUMBER));
        photos = new ViewModelProvider(this).get(QuestionPhotoModel.class);
        photos.initialize(owner, noteId, model);
        editor = new ViewModelProvider(this).get(QuestionNoteModel.class);
        editor.initialize(owner, args.getString(FirestorePaths.EXTRA_EXAM_ID),
                args.getString(FirestorePaths.EXTRA_SUBJECT),
                args.getInt(FirestorePaths.EXTRA_QUESTION_NUMBER), model);
        uploads = new ViewModelProvider(this).get(QuestionPhotoUploadModel.class);
        uploads.initialize(owner, args.getString(FirestorePaths.EXTRA_EXAM_ID),
                args.getString(FirestorePaths.EXTRA_SUBJECT),
                args.getInt(FirestorePaths.EXTRA_QUESTION_NUMBER), model);
        remotePhotos = new ViewModelProvider(this).get(QuestionRemotePhotoModel.class);
        remotePhotos.initialize(owner, args.getString(FirestorePaths.EXTRA_EXAM_ID),
                args.getString(FirestorePaths.EXTRA_SUBJECT),
                args.getInt(FirestorePaths.EXTRA_QUESTION_NUMBER), model);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        applyInsets(view);

        Bundle args = requireArguments();
        int questionNumber = args.getInt(FirestorePaths.EXTRA_QUESTION_NUMBER);
        TextView title = view.findViewById(R.id.question_title);
        title.setText(getString(R.string.question_number_title, questionNumber));
        TextView elective = view.findViewById(R.id.question_elective);
        String electiveName = args.getString(ELECTIVE);
        elective.setText(electiveName);
        elective.setVisibility(electiveName == null || electiveName.isEmpty() ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.question_error_rate).setVisibility(View.GONE);
        view.findViewById(R.id.question_back).setOnClickListener(button -> dismiss());
        view.findViewById(R.id.question_capture_photo).setOnClickListener(button -> launchCamera());
        view.findViewById(R.id.question_camera_settings).setOnClickListener(button -> {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + requireContext().getPackageName())));
            } catch (ActivityNotFoundException failure) {
                Toast.makeText(requireContext(), R.string.question_camera_settings_unavailable, Toast.LENGTH_SHORT).show();
            }
        });
        renderCameraPermission(view);
        view.findViewById(R.id.question_photo_reload).setOnClickListener(button -> remotePhotos.retry());
        view.findViewById(R.id.question_photo_upload).setOnClickListener(button -> {
            QuestionPhotoModel.State photo = photos.state().getValue();
            if (canEdit() && photo != null && !photo.busy && !photo.capturing) uploads.upload();
        });
        View community = view.findViewById(R.id.question_community_action);
        community.setOnClickListener(button -> {
            if (!canEdit() || (model != null && model.isDemo())) {
                Toast.makeText(requireContext(), R.string.question_community_demo, Toast.LENGTH_SHORT).show();
                return;
            }
            if (requireActivity() instanceof MainActivity
                    && ((MainActivity) requireActivity()).openQuestionCommunity(
                            args.getString(FirestorePaths.EXTRA_EXAM_ID),
                            args.getString(FirestorePaths.EXTRA_SUBJECT), electiveName, questionNumber)) {
                // Both dialogs belong to Home; neither should cover the community tab.
                androidx.fragment.app.Fragment review = getParentFragmentManager()
                        .findFragmentByTag(HomeReviewDialog.TAG);
                dismiss();
                if (review instanceof HomeReviewDialog) ((HomeReviewDialog) review).dismiss();
            } else if (requireActivity() instanceof ExamDetailActivity) {
                // 시험 상세에서 열었으면 MainActivity로 문항 정보를 보내 커뮤니티 탭 열기
                Intent intent = new Intent(requireContext(), MainActivity.class);
                intent.putExtra(FirestorePaths.EXTRA_EXAM_ID, args.getString(FirestorePaths.EXTRA_EXAM_ID));
                intent.putExtra(FirestorePaths.EXTRA_SUBJECT, args.getString(FirestorePaths.EXTRA_SUBJECT));
                intent.putExtra(FirestorePaths.EXTRA_QUESTION_NUMBER, questionNumber);
                intent.putExtra(ELECTIVE, electiveName);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                dismiss();
                startActivity(intent);
            } else {
                Toast.makeText(requireContext(), R.string.question_community_unavailable, Toast.LENGTH_SHORT).show();
            }
        });

        TextView comment = view.findViewById(R.id.question_comment);
        SwitchCompat done = view.findViewById(R.id.question_review_done);
        TextView status = view.findViewById(R.id.question_note_status);
        TextView save = view.findViewById(R.id.question_note_save);
        // Disable widget state restoration: the account's draft is the source of truth.
        comment.setSaveEnabled(false);
        done.setSaveEnabled(false);
        comment.setEnabled(false);
        done.setEnabled(false);
        if (model != null) {
            model.data().observe(getViewLifecycleOwner(), data -> {
                if (!canEdit()) {
                    dismissAllowingStateLoss();
                    return;
                }
            });
        }
        comment.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                if (canEdit()) editor.editComment(text.toString());
            }
        });
        done.setOnCheckedChangeListener((button, checked) -> {
            if (canEdit()) editor.editDone(checked);
        });
        save.setOnClickListener(button -> {
            if (editor.isLoaded()) editor.save(); else editor.load();
        });
        editor.status().observe(getViewLifecycleOwner(), message -> {
            if (!canEdit()) return;
            if (editor.isLoaded()) {
                if (!comment.getText().toString().equals(editor.comment())) {
                    comment.setText(editor.comment());
                }
                done.setChecked(editor.done());
            }
            comment.setEnabled(editor.editable());
            done.setEnabled(editor.editable());
            status.setText(message);
            save.setText(editor.isLoaded() ? R.string.question_note_save : R.string.question_note_retry);
            save.setEnabled(editor.editable() || message == R.string.question_note_load_failed);
            community.setEnabled(!editor.isSaving());
        });
        photos.state().observe(getViewLifecycleOwner(), state -> {
            if (canEdit() && state.photo != null && observedPhoto != state.photo) {
                observedPhoto = state.photo;
                uploads.refresh();
            }
            renderPhotos(view);
            renderPhotoActions(view);
        });
        remotePhotos.state().observe(getViewLifecycleOwner(), state -> {
            renderPhotos(view);
            renderPhotoActions(view);
        });
        uploads.state().observe(getViewLifecycleOwner(), state -> {
            if (!canEdit()) return;
            if (state.phase == QuestionPhotoUploadModel.Phase.SAVED) {
                editor.photoSaved(state.storagePath, state.url);
            }
            renderPhotoActions(view);
        });
    }

    private void renderPhotos(View view) {
        QuestionPhotoModel.State local = photos.state().getValue();
        QuestionRemotePhotoModel.State remote = remotePhotos.state().getValue();
        boolean allowed = canEdit();
        boolean hasLocal = local != null && local.photo != null;
        Bitmap selected = hasLocal ? local.photo : remote == null ? null : remote.photo;
        showPhoto(view, allowed ? selected : null);
        int message = local == null ? 0 : local.message;
        if (message == 0 && local != null && local.busy) message = R.string.question_photo_processing;
        if (message == 0 && !hasLocal && remote != null) message = remote.message;
        if (!allowed) message = R.string.question_photo_upload_account;
        TextView status = view.findViewById(R.id.question_photo_status);
        status.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        if (message != 0) status.setText(message);
        View retry = view.findViewById(R.id.question_photo_reload);
        retry.setVisibility(allowed && !hasLocal && remote != null && remote.message == R.string.question_photo_remote_failed
                ? View.VISIBLE : View.GONE);
        retry.setEnabled(remote != null && !remote.busy && local != null && !local.busy && !local.capturing);
    }

    private void renderPhotoActions(View view) {
        QuestionPhotoModel.State photo = photos.state().getValue();
        QuestionPhotoUploadModel.State upload = uploads.state().getValue();
        boolean available = photo != null && !photo.busy && !photo.capturing && canEdit();
        view.findViewById(R.id.question_capture_photo).setEnabled(available && upload != null && !upload.busy);
        TextView action = view.findViewById(R.id.question_photo_upload);
        action.setVisibility(photo != null && photo.photo != null ? View.VISIBLE : View.GONE);
        action.setEnabled(available && upload != null && upload.canUpload);
        action.setText(upload != null && upload.phase == QuestionPhotoUploadModel.Phase.ERROR
                ? R.string.question_photo_upload_retry : R.string.question_photo_upload);
        TextView status = view.findViewById(R.id.question_photo_upload_status);
        int message = upload == null ? 0 : upload.message;
        status.setVisibility(message != 0 && photo != null && photo.photo != null ? View.VISIBLE : View.GONE);
        if (message != 0) status.setText(message == R.string.question_photo_upload_progress
                ? getString(message, upload.progress) : getString(message));
        renderCameraPermission(view);
    }

    private boolean hasCameraPermission() {
        return ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasRequestedCameraPermission() {
        return requireContext().getSharedPreferences(CAMERA_PERMISSION_PREFS, Context.MODE_PRIVATE)
                .getBoolean("requested", false);
    }

    private void requestCameraPermission(boolean captureAfterGrant) {
        if (cameraRequestPending || !canEdit()) return;
        cameraRequestPending = true;
        captureAfterPermission = captureAfterGrant;
        requireContext().getSharedPreferences(CAMERA_PERMISSION_PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean("requested", true).apply();
        cameraPermission.launch(Manifest.permission.CAMERA);
    }

    private void explainCameraPermission() {
        if (permissionExplanation != null && permissionExplanation.isShowing()) return;
        permissionExplanation = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.question_camera_permission_title)
                .setMessage(R.string.question_camera_permission_rationale)
                .setNegativeButton(R.string.question_camera_permission_later, null)
                .setPositiveButton(R.string.question_camera_permission_request,
                        (dialog, which) -> requestCameraPermission(true)).show();
    }

    private void renderCameraPermission(View view) {
        boolean denied = !hasCameraPermission() && hasRequestedCameraPermission() && !cameraRequestPending;
        TextView status = view.findViewById(R.id.question_camera_permission_status);
        status.setVisibility(denied ? View.VISIBLE : View.GONE);
        status.setText(R.string.question_camera_permission_denied);
        view.findViewById(R.id.question_camera_settings).setVisibility(
                denied && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                        ? View.VISIBLE : View.GONE);
    }

    @Override public void onResume() {
        super.onResume();
        if (canEdit() && !hasCameraPermission() && !hasRequestedCameraPermission()) {
            requestCameraPermission(false);
        }
        if (getView() != null) renderCameraPermission(requireView());
    }

    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(CAMERA_REQUEST_PENDING, cameraRequestPending);
        outState.putBoolean(CAPTURE_AFTER_PERMISSION, captureAfterPermission);
        super.onSaveInstanceState(outState);
    }

    @Override public void onDestroyView() {
        if (permissionExplanation != null) permissionExplanation.dismiss();
        permissionExplanation = null;
        super.onDestroyView();
    }

    private boolean canEdit() {
        if (model == null) return owner != null && owner.equals(FirebaseAuth.getInstance().getUid());
        return owner != null && owner.equals(model.owner());
    }

    private void launchCamera() {
        QuestionPhotoUploadModel.State upload = uploads.state().getValue();
        if (!canEdit() || upload == null || upload.busy) {
            return;
        }
        if (!hasCameraPermission()) {
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) explainCameraPermission();
            else requestCameraPermission(true);
            return;
        }
        Uri output = photos.beginCapture();
        if (output == null) return;
        try {
            camera.launch(output);
        } catch (ActivityNotFoundException failure) {
            photos.launchFailed(R.string.question_camera_unavailable);
        } catch (SecurityException failure) {
            photos.launchFailed(R.string.question_camera_denied);
        }
    }

    private void showPhoto(View view, Bitmap photo) {
        boolean hasPhoto = photo != null;
        ImageView preview = view.findViewById(R.id.question_photo);
        preview.setImageBitmap(photo);
        preview.setVisibility(hasPhoto ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.question_photo_label).setVisibility(hasPhoto ? View.GONE : View.VISIBLE);
        view.findViewById(R.id.question_photo_privacy_label).setVisibility(hasPhoto ? View.GONE : View.VISIBLE);
        View controls = view.findViewById(R.id.question_photo_placeholder);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) controls.getLayoutParams();
        params.width = hasPhoto ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
        params.gravity = hasPhoto ? Gravity.BOTTOM | Gravity.END : Gravity.CENTER;
        controls.setLayoutParams(params);
        TextView capture = view.findViewById(R.id.question_capture_photo);
        capture.setText(hasPhoto ? R.string.question_retake_photo : R.string.question_take_photo);
    }

    private void applyInsets(View view) {
        int left = view.getPaddingLeft();
        int right = view.getPaddingRight();
        int bottom = view.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(view, (target, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            int ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            target.setPadding(left + bars.left, bars.top, right + bars.right,
                    bottom + Math.max(bars.bottom, ime));
            return insets;
        });
    }

    // 시험 상세에서 열었으면 닫힐 때 정리 상태 새로고침
    @Override
    public void onDismiss(@NonNull android.content.DialogInterface dialog) {
        super.onDismiss(dialog);
        if (getActivity() instanceof ExamDetailActivity) {
            ((ExamDetailActivity) getActivity()).loadNotes();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        Window window = requireDialog().getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            WindowCompat.getInsetsController(window, window.getDecorView()).setAppearanceLightStatusBars(true);
            WindowCompat.getInsetsController(window, window.getDecorView()).setAppearanceLightNavigationBars(true);
            ViewCompat.requestApplyInsets(requireView());
        }
    }
}
