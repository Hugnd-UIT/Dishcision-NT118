package com.example.dishcision;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.dishcision.network.ApiClient;
import com.example.dishcision.network.ImageLoader;
import com.example.dishcision.network.SendChatMessageRequest;
import com.example.dishcision.network.SendChatMessageResponse;
import com.example.dishcision.network.StoriesResponse;
import com.example.dishcision.network.StoryModel;
import com.example.dishcision.network.TokenManager;

import java.util.ArrayList;
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class StoryActivity extends AppCompatActivity {

    public static final String EXTRA_USER_ID = "extra_user_id";
    public static final String EXTRA_STORE_NAME = "extra_store_name";
    public static final String EXTRA_STORY_ID = "extra_story_id";

    private ImageView btnCloseStory;
    private ImageView imgStoryPhoto;
    private ImageView imgStoryAvatar;
    private LinearLayout layoutStoryAuthorInfo;
    private View containerStoryAvatar;
    private TextView tvStoryStoreName;
    private TextView tvStoryMeta;
    private TextView tvStoryTitle;
    private TextView tvStorySubtitle;
    private View layoutReplyInput;
    private EditText edtReply;
    private ImageView btnSendReply;
    private ImageView btnStoryShare;
    private View btnPrevStory;
    private View btnNextStory;
    private LinearLayout progressSegments;

    private final List<StoryModel> stories = new ArrayList<>();
    private final List<View> segmentViews = new ArrayList<>();
    private int currentStoryIndex = 0;
    private int filterUserId = -1;
    private String filterStoreName = null;
    private int targetStoryId = -1;
    private int currentLoggedInUserId = -1;
    private boolean isSendingReply = false;

    private static final long STORY_DURATION_MS = 5000;
    private static final String[] REACTIONS = {"❤️", "😂", "😮", "😢", "🔥", "👍"};
    private static final String PREFS = "DishcisionPrefs";
    private static final String PREF_MUTED_USERS = "muted_story_users";
    private static final String PREF_FIT = "story_fit_image";
    private TextView btnStoryPause;
    private View btnStoryMore;
    private LinearLayout layoutReactions;
    private android.animation.ValueAnimator progressAnimator;
    private boolean userPaused = false;
    private boolean holdPaused = false;
    private int dialogsOpen = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_story);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_story), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        ApiClient.init(this);
        TokenManager tm = new TokenManager(this);
        currentLoggedInUserId = tm.getUserId();

        filterUserId = getIntent().getIntExtra(EXTRA_USER_ID, -1);
        if (filterUserId <= 0 && getIntent().hasExtra("USER_ID")) {
            filterUserId = getIntent().getIntExtra("USER_ID", -1);
        }
        filterStoreName = getIntent().getStringExtra(EXTRA_STORE_NAME);
        if (TextUtils.isEmpty(filterStoreName) && getIntent().hasExtra("STORE_NAME")) {
            filterStoreName = getIntent().getStringExtra("STORE_NAME");
        }
        targetStoryId = getIntent().getIntExtra(EXTRA_STORY_ID, -1);
        if (targetStoryId <= 0 && getIntent().hasExtra("STORY_ID")) {
            targetStoryId = getIntent().getIntExtra("STORY_ID", -1);
        }

        initViews();
        setupListeners();
        loadStories();
    }

    private void initViews() {
        btnCloseStory = findViewById(R.id.btnCloseStory);
        imgStoryPhoto = findViewById(R.id.imgStoryPhoto);
        imgStoryAvatar = findViewById(R.id.imgStoryAvatar);
        containerStoryAvatar = findViewById(R.id.containerStoryAvatar);
        layoutStoryAuthorInfo = findViewById(R.id.layoutStoryAuthorInfo);
        tvStoryStoreName = findViewById(R.id.tvStoryStoreName);
        tvStoryMeta = findViewById(R.id.tvStoryMeta);
        tvStoryTitle = findViewById(R.id.tvStoryTitle);
        tvStorySubtitle = findViewById(R.id.tvStorySubtitle);
        layoutReplyInput = findViewById(R.id.layoutReplyInput);
        edtReply = findViewById(R.id.edtReply);
        btnSendReply = findViewById(R.id.btnSendReply);
        btnStoryShare = findViewById(R.id.btnStoryShare);
        btnPrevStory = findViewById(R.id.btnPrevStory);
        btnNextStory = findViewById(R.id.btnNextStory);
        progressSegments = findViewById(R.id.progressSegments);
        btnStoryPause = findViewById(R.id.btnStoryPause);
        btnStoryMore = findViewById(R.id.btnStoryMore);
        layoutReactions = findViewById(R.id.layoutReactions);
        applyImageFit();
        buildReactions();
    }

    private void applyImageFit() {
        boolean fit = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_FIT, false);
        if (imgStoryPhoto != null) {
            imgStoryPhoto.setScaleType(fit ? ImageView.ScaleType.FIT_CENTER : ImageView.ScaleType.CENTER_CROP);
        }
    }

    private void buildReactions() {
        if (layoutReactions == null) return;
        float d = getResources().getDisplayMetrics().density;
        for (String emoji : REACTIONS) {
            TextView t = new TextView(this);
            t.setText(emoji);
            t.setTextSize(26);
            t.setGravity(android.view.Gravity.CENTER);
            t.setPadding((int) (8 * d), (int) (4 * d), (int) (8 * d), (int) (4 * d));
            t.setOnClickListener(v -> sendStoryReplyText(emoji, null));
            layoutReactions.addView(t);
        }
    }

    // ── Timer 5s/story, giữ ngón tay hoặc nút ⏸ để dừng ──
    private void startProgress() {
        if (progressAnimator != null) progressAnimator.cancel();
        for (int i = 0; i < segmentViews.size(); i++) {
            ((ProgressBar) segmentViews.get(i)).setProgress(i < currentStoryIndex ? 1000 : 0);
        }
        if (currentStoryIndex >= segmentViews.size()) return;
        final ProgressBar cur = (ProgressBar) segmentViews.get(currentStoryIndex);
        progressAnimator = android.animation.ValueAnimator.ofInt(0, 1000);
        progressAnimator.setDuration(STORY_DURATION_MS);
        progressAnimator.setInterpolator(new android.view.animation.LinearInterpolator());
        progressAnimator.addUpdateListener(a -> cur.setProgress((int) a.getAnimatedValue()));
        progressAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(android.animation.Animator a) {
                if (cancelled || isFinishing() || isDestroyed()) return;
                goNextStory();
            }
        });
        progressAnimator.start();
        syncPause();
    }

    private void syncPause() {
        boolean shouldPause = userPaused || holdPaused || dialogsOpen > 0;
        if (progressAnimator != null) {
            if (shouldPause && progressAnimator.isRunning() && !progressAnimator.isPaused()) progressAnimator.pause();
            else if (!shouldPause && progressAnimator.isPaused()) progressAnimator.resume();
        }
        if (musicPlayer != null && musicPrepared) {
            try {
                if (shouldPause && musicPlayer.isPlaying()) musicPlayer.pause();
                else if (!shouldPause && !musicPlayer.isPlaying()) musicPlayer.start();
            } catch (Exception ignored) { }
        }
        if (btnStoryPause != null) btnStoryPause.setText(userPaused ? "►" : "||");
    }

    private void goNextStory() {
        if (currentStoryIndex < stories.size() - 1) {
            currentStoryIndex++;
            updateStoryView();
        } else {
            finish();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { if (musicPlayer != null && musicPlayer.isPlaying()) musicPlayer.pause(); } catch (Exception ignored) { }
        dialogsOpen++;
        syncPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        try { if (musicPlayer != null && !musicPlayer.isPlaying()) musicPlayer.start(); } catch (Exception ignored) { }
        if (dialogsOpen > 0) dialogsOpen--;
        syncPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopMusic();
        if (progressAnimator != null) progressAnimator.cancel();
    }

    private java.util.Set<String> mutedUsers() {
        return new java.util.HashSet<>(getSharedPreferences(PREFS, MODE_PRIVATE)
                .getStringSet(PREF_MUTED_USERS, new java.util.HashSet<>()));
    }

    private void showOptionsMenu() {
        if (stories.isEmpty()) return;
        final StoryModel story = stories.get(currentStoryIndex);
        final boolean own = currentLoggedInUserId > 0 && story.userId == currentLoggedInUserId;
        final String name = !TextUtils.isEmpty(story.userFullName) ? story.userFullName : story.username;
        final boolean fit = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_FIT, false);

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add("Sao chép liên kết ảnh");
        actions.add(() -> {
            String link = ApiClient.normalizeMediaUrl(story.mediaUrl);
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && !TextUtils.isEmpty(link)) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("story", link));
                Toast.makeText(this, "Đã sao chép liên kết", Toast.LENGTH_SHORT).show();
            }
        });
        labels.add(fit ? "Hiển thị ảnh: lấp đầy khung" : "Hiển thị ảnh: vừa khung (không cắt)");
        actions.add(() -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_FIT, !fit).apply();
            applyImageFit();
        });
        if (!own) {
            labels.add("Tắt tin của " + name);
            actions.add(() -> {
                java.util.Set<String> set = mutedUsers();
                set.add(String.valueOf(story.userId));
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putStringSet(PREF_MUTED_USERS, set).apply();
                Toast.makeText(this, "Đã tắt tin của " + name, Toast.LENGTH_SHORT).show();
                finish();
            });
            labels.add("Báo cáo story");
            actions.add(() -> {
                Intent i = new Intent(this, ReportContentActivity.class);
                i.putExtra("REPORTED_USER_ID", story.userId);
                i.putExtra("TARGET_TITLE", "Story của " + name);
                i.putExtra("TARGET_EXCERPT", story.caption);
                startActivity(i);
            });
        }

        dialogsOpen++;
        syncPause();
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .setOnDismissListener(d -> { dialogsOpen--; syncPause(); })
                .show();
    }

    private void loadStories() {
        Integer userIdParam = filterUserId > 0 ? filterUserId : null;
        String storeNameParam = !TextUtils.isEmpty(filterStoreName) ? filterStoreName.trim() : null;

        ApiClient.getApiService().getStories(userIdParam, storeNameParam).enqueue(new Callback<StoriesResponse>() {
            @Override
            public void onResponse(@NonNull Call<StoriesResponse> call, @NonNull Response<StoriesResponse> response) {
                if (isFinishing() || isDestroyed()) return;

                if (!response.isSuccessful()) {
                    Toast.makeText(StoryActivity.this, "Không thể tải story (mã " + response.code() + ")", Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }

                if (response.body() == null || response.body().data == null || response.body().data.isEmpty()) {
                    Toast.makeText(StoryActivity.this, "Chưa có story nào để hiển thị", Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }

                stories.clear();
                stories.addAll(response.body().data);
                if (filterUserId <= 0) {
                    java.util.Set<String> muted = mutedUsers();
                    stories.removeIf(s -> muted.contains(String.valueOf(s.userId)));
                    if (stories.isEmpty()) {
                        Toast.makeText(StoryActivity.this, "Chưa có story nào để hiển thị", Toast.LENGTH_SHORT).show();
                        finish();
                        return;
                    }
                }
                // Xem story của 1 người: cũ → mới (kiểu Instagram)
                if (filterUserId > 0) java.util.Collections.reverse(stories);
                currentStoryIndex = 0;
                if (targetStoryId > 0) {
                    for (int i = 0; i < stories.size(); i++) {
                        if (stories.get(i).id == targetStoryId) {
                            currentStoryIndex = i;
                            break;
                        }
                    }
                }

                buildProgressSegments();
                updateStoryView();
            }

            @Override
            public void onFailure(@NonNull Call<StoriesResponse> call, @NonNull Throwable t) {
                if (isFinishing() || isDestroyed()) return;
                Toast.makeText(StoryActivity.this, "Không thể tải story: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                finish();
            }
        });
    }

    private void buildProgressSegments() {
        if (progressSegments == null) return;
        progressSegments.removeAllViews();
        segmentViews.clear();

        int count = stories.size();
        int marginPx = (int) (4 * getResources().getDisplayMetrics().density);
        for (int i = 0; i < count; i++) {
            ProgressBar seg = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            seg.setMax(1000);
            seg.setIndeterminate(false);
            seg.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
            seg.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x66FFFFFF));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            if (i > 0) params.setMarginStart(marginPx);
            seg.setLayoutParams(params);
            progressSegments.addView(seg);
            segmentViews.add(seg);
        }
    }

    private void updateStoryView() {
        if (stories.isEmpty()) return;
        if (currentStoryIndex < 0) currentStoryIndex = 0;
        if (currentStoryIndex >= stories.size()) currentStoryIndex = stories.size() - 1;

        StoryModel story = stories.get(currentStoryIndex);
        String displayName = !TextUtils.isEmpty(story.userFullName)
                ? story.userFullName
                : (!TextUtils.isEmpty(story.username) ? story.username : "Dishcision");

        if (tvStoryStoreName != null) tvStoryStoreName.setText(displayName);
        if (tvStoryTitle != null) tvStoryTitle.setText(displayName);
        if (tvStoryMeta != null) {
            tvStoryMeta.setText(!TextUtils.isEmpty(story.username) ? "@" + story.username : "");
        }
        if (tvStorySubtitle != null) {
            tvStorySubtitle.setText(story.caption != null ? story.caption : "");
        }

        if (imgStoryPhoto != null) {
            imgStoryPhoto.setImageDrawable(null);
            if (!TextUtils.isEmpty(story.mediaUrl)) {
                ImageLoader.loadImage(imgStoryPhoto, story.mediaUrl);
            }
        }

        if (imgStoryAvatar != null) {
            imgStoryAvatar.setImageResource(R.drawable.ic_profile);
            if (!TextUtils.isEmpty(story.userAvatar)) {
                ImageLoader.loadAvatar(imgStoryAvatar, story.userAvatar);
            }
        }

        boolean isOwnStory = currentLoggedInUserId > 0 && story.userId == currentLoggedInUserId;
        if (layoutReplyInput != null) {
            layoutReplyInput.setVisibility(isOwnStory ? View.GONE : View.VISIBLE);
        }
        if (btnSendReply != null) {
            btnSendReply.setVisibility(isOwnStory ? View.GONE : View.VISIBLE);
        }
        if (btnStoryShare != null) {
            btnStoryShare.setVisibility(isOwnStory ? View.VISIBLE : View.GONE);
        }
        if (edtReply != null && !isOwnStory) {
            edtReply.setHint("Nhắn tin cho " + displayName + "...");
        }

        if (layoutReactions != null) layoutReactions.setVisibility(isOwnStory ? View.GONE : View.VISIBLE);
        playMusicFor(story.caption);
        startProgress();
    }

    // Tên bài trong chú thích ("🎵 Tên - Nghệ sĩ") → file nhạc trên server (khớp STORY_MUSIC_TRACKS ở backend).
    private static final String[][] TRACKS = {
            {"airport lounge", "track_01_airport_lounge.mp3"}, {"apero hour", "track_02_apero_hour.mp3"},
            {"as i figure", "track_03_as_i_figure.mp3"}, {"awesome call", "track_04_awesome_call.mp3"},
            {"backbay lounge", "track_05_backbay_lounge.mp3"}, {"bass soli", "track_06_bass_soli.mp3"},
            {"bossa antigua", "track_07_bossa_antigua.mp3"}, {"cool blast", "track_08_cool_blast.mp3"},
            {"cool vibes", "track_09_cool_vibes.mp3"}, {"corncob", "track_10_corncob.mp3"}};
    private android.media.MediaPlayer musicPlayer;
    private String currentMusicFile = "";
    private boolean musicPrepared = false;

    /** File nhạc ứng với dòng "🎵 Tên - Nghệ sĩ" trong chú thích; "" nếu không có. */
    static String musicFileFor(String caption) {
        String file = "";
        if (caption != null) {
            for (String line : caption.split("\n")) {
                if (!line.startsWith("🎵")) continue;
                String name = line.substring(2).trim().toLowerCase(java.util.Locale.ROOT);
                for (String[] t : TRACKS) if (name.startsWith(t[0])) file = t[1];
            }
        }
        return file;
    }

    static String musicUrl(String file) {
        return ApiClient.getBaseUrl().replaceAll("/api/v1/?$", "") + "/uploads/audio/" + file;
    }

    private void playMusicFor(String caption) {
        String file = musicFileFor(caption);
        if (file.equals(currentMusicFile) && musicPlayer != null) return;
        stopMusic();
        currentMusicFile = file;
        if (file.isEmpty()) return;
        try {
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            mp.setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(musicUrl(file));
            mp.setLooping(true);
            mp.setOnPreparedListener(p -> {
                if (!isFinishing() && musicPlayer == p) {
                    musicPrepared = true;
                    boolean shouldPause = userPaused || holdPaused || dialogsOpen > 0;
                    if (!shouldPause) p.start();
                }
            });
            mp.setOnErrorListener((p, w, e) -> true);
            musicPlayer = mp;
            mp.prepareAsync();
        } catch (Exception ignored) { }
    }

    private void stopMusic() {
        musicPrepared = false;
        if (musicPlayer != null) {
            try { musicPlayer.release(); } catch (Exception ignored) { }
            musicPlayer = null;
        }
        currentMusicFile = "";
    }

    private void setupListeners() {
        if (btnCloseStory != null) {
            btnCloseStory.setOnClickListener(v -> finish());
        }

        View.OnClickListener openAuthorProfile = v -> {
            if (stories.isEmpty()) return;
            StoryModel story = stories.get(currentStoryIndex);
            if (story.userId > 0) {
                Intent intent = new Intent(this, UserProfileActivity.class);
                intent.putExtra("USER_ID", String.valueOf(story.userId));
                intent.putExtra("USER_NAME", story.userFullName);
                startActivity(intent);
            }
        };
        if (containerStoryAvatar != null) containerStoryAvatar.setOnClickListener(openAuthorProfile);
        if (layoutStoryAuthorInfo != null) layoutStoryAuthorInfo.setOnClickListener(openAuthorProfile);

        if (btnPrevStory != null) {
            btnPrevStory.setOnClickListener(v -> {
                if (stories.isEmpty()) return;
                if (currentStoryIndex > 0) {
                    currentStoryIndex--;
                    updateStoryView();
                } else {
                    Toast.makeText(this, "Đã ở story đầu tiên", Toast.LENGTH_SHORT).show();
                }
            });
        }

        if (btnNextStory != null) {
            btnNextStory.setOnClickListener(v -> {
                if (stories.isEmpty()) {
                    finish();
                    return;
                }
                goNextStory();
            });
        }

        // Giữ ngón tay trên ảnh = dừng, thả ra = chạy tiếp
        View.OnLongClickListener hold = v -> { holdPaused = true; syncPause(); return true; };
        View.OnTouchListener release = (v, e) -> {
            int a = e.getActionMasked();
            if ((a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) && holdPaused) {
                holdPaused = false;
                syncPause();
            }
            return false;
        };
        for (View v : new View[]{btnPrevStory, btnNextStory}) {
            if (v == null) continue;
            v.setOnLongClickListener(hold);
            v.setOnTouchListener(release);
        }
        if (btnStoryPause != null) {
            btnStoryPause.setOnClickListener(v -> { userPaused = !userPaused; syncPause(); });
        }
        if (btnStoryMore != null) btnStoryMore.setOnClickListener(v -> showOptionsMenu());

        if (btnStoryShare != null) {
            btnStoryShare.setOnClickListener(v -> shareCurrentStory());
        }

        if (btnSendReply != null) {
            btnSendReply.setOnClickListener(v -> showReplyPopup());
        }

        if (layoutReplyInput != null) {
            layoutReplyInput.setOnClickListener(v -> showReplyPopup());
        }

        if (edtReply != null) {
            edtReply.setOnClickListener(v -> showReplyPopup());
        }
    }

    private void showReplyPopup() {
        if (stories.isEmpty()) return;
        StoryModel story = stories.get(currentStoryIndex);
        if (currentLoggedInUserId > 0 && story.userId == currentLoggedInUserId) return;

        com.google.android.material.bottomsheet.BottomSheetDialog dialog =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);
        View sheetView = getLayoutInflater().inflate(R.layout.layout_dialog_story_reply, null);
        dialog.setContentView(sheetView);

        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }

        TextView tvTitle = sheetView.findViewById(R.id.tvReplyPopupTitle);
        View btnClose = sheetView.findViewById(R.id.btnCloseReplyPopup);
        EditText edtPopupReply = sheetView.findViewById(R.id.edtPopupStoryReply);
        View btnPopupSend = sheetView.findViewById(R.id.btnPopupSendReply);

        String displayName = !TextUtils.isEmpty(story.userFullName) ? story.userFullName : story.username;
        if (tvTitle != null && !TextUtils.isEmpty(displayName)) {
            tvTitle.setText("Nhắn tin cho " + displayName);
        }
        if (btnClose != null) {
            btnClose.setOnClickListener(v -> dialog.dismiss());
        }

        Runnable doSend = () -> {
            if (edtPopupReply == null) return;
            String text = edtPopupReply.getText().toString().trim();
            if (text.isEmpty()) {
                Toast.makeText(this, "Vui lòng nhập nội dung phản hồi", Toast.LENGTH_SHORT).show();
                return;
            }
            sendStoryReplyText(text, dialog);
        };

        if (btnPopupSend != null) {
            btnPopupSend.setOnClickListener(v -> doSend.run());
        }
        if (edtPopupReply != null) {
            edtPopupReply.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                    doSend.run();
                    return true;
                }
                return false;
            });
            edtPopupReply.post(() -> edtPopupReply.requestFocus());
        }

        dialogsOpen++;
        syncPause();
        dialog.setOnDismissListener(d -> { dialogsOpen--; syncPause(); });
        dialog.show();
    }

    private void sendStoryReplyText(String replyText, com.google.android.material.bottomsheet.BottomSheetDialog dialog) {
        if (stories.isEmpty() || isSendingReply) return;
        if (replyText == null || replyText.trim().isEmpty()) return;

        String authHeader = ApiClient.getAuthHeader(this);
        if (authHeader.isEmpty()) {
            Toast.makeText(this, "Vui lòng đăng nhập để nhắn tin phản hồi", Toast.LENGTH_SHORT).show();
            return;
        }

        StoryModel story = stories.get(currentStoryIndex);
        if (story.userId <= 0 || (currentLoggedInUserId > 0 && story.userId == currentLoggedInUserId)) {
            return;
        }

        isSendingReply = true;
        String payloadText = !TextUtils.isEmpty(story.caption)
                ? "Phản hồi story (\"" + story.caption + "\"): " + replyText
                : "Phản hồi story: " + replyText;

        ApiClient.getApiService().sendChatMessage(authHeader, story.userId, new SendChatMessageRequest(payloadText, null))
                .enqueue(new Callback<SendChatMessageResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<SendChatMessageResponse> call, @NonNull Response<SendChatMessageResponse> response) {
                        isSendingReply = false;
                        if (response.isSuccessful()) {
                            if (edtReply != null) edtReply.setText("");
                            if (dialog != null && dialog.isShowing()) dialog.dismiss();
                            Toast.makeText(StoryActivity.this, "Đã gửi phản hồi qua tin nhắn", Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(StoryActivity.this, "Không thể gửi phản hồi (mã " + response.code() + ")", Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<SendChatMessageResponse> call, @NonNull Throwable t) {
                        isSendingReply = false;
                        Toast.makeText(StoryActivity.this, "Lỗi kết nối: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void shareCurrentStory() {
        if (stories.isEmpty()) return;
        StoryModel story = stories.get(currentStoryIndex);
        String authorName = !TextUtils.isEmpty(story.userFullName) ? story.userFullName : story.username;
        StringBuilder shareText = new StringBuilder();
        shareText.append("Xem story của ").append(authorName).append(" trên Dishcision");
        if (!TextUtils.isEmpty(story.caption)) {
            shareText.append(": ").append(story.caption);
        }
        String mediaLink = ApiClient.normalizeMediaUrl(story.mediaUrl);
        if (!TextUtils.isEmpty(mediaLink)) {
            shareText.append("\n").append(mediaLink);
        }

        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        sendIntent.putExtra(Intent.EXTRA_TEXT, shareText.toString());
        startActivity(Intent.createChooser(sendIntent, "Chia sẻ story"));
    }
}
