package com.example.dishcision;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.dishcision.network.ApiClient;
import com.example.dishcision.network.AuthResponse;
import com.example.dishcision.network.CreateStoryRequest;
import com.example.dishcision.network.CreateStoryResponse;
import com.example.dishcision.network.FollowingRestaurantsResponse;
import com.example.dishcision.network.ImageLoader;
import com.example.dishcision.network.ImageOrientationHelper;
import com.example.dishcision.network.TokenManager;
import com.example.dishcision.network.UploadResponse;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class FavoriteRestaurantsActivity extends AppCompatActivity {

    private ImageView btnBack;
    private ImageView btnNotification;
    private EditText edtSearch;
    private TextView tvSummaryBadge;

    private TextView chipAll;
    private TextView chipOpen;
    private TextView chipNearMe;
    private TextView currentActiveChip;

    private TextView tvStoriesHeader;
    private HorizontalScrollView scrollStories;
    private LinearLayout layoutStoriesContainer;
    private LinearLayout layoutStoresContainer;
    private TextView tvEmptyStores;

    private final List<FollowingRestaurantsResponse.StoreItem> loadedStores = new ArrayList<>();
    private final List<FollowingRestaurantsResponse.StoryItem> loadedStories = new ArrayList<>();

    private ActivityResultLauncher<String> storyImagePickerLauncher;
    private static final int MAX_STORY_IMAGES = 5;
    private final List<Uri> currentPickedStoryUris = new ArrayList<>();
    private String currentSelectedMusic = "";
    private ImageView popupImgStoryPreview;
    private LinearLayout popupLayoutNoImage;
    private TextView popupBtnChangePhoto;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_favorite_restaurants);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_favorite_restaurants), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        ApiClient.init(this);
        initViews();
        setupListeners();
        setupStoryPicker();
    }

    @Override
    protected void onResume() {
        super.onResume();
        fetchRestaurantsFromBackend();
    }

    private void initViews() {
        btnBack = findViewById(R.id.btnBack);
        btnNotification = findViewById(R.id.btnNotification);
        edtSearch = findViewById(R.id.edtSearch);
        tvSummaryBadge = findViewById(R.id.tvSummaryBadge);

        chipAll = findViewById(R.id.chipAll);
        chipOpen = findViewById(R.id.chipOpen);
        chipNearMe = findViewById(R.id.chipNearMe);
        currentActiveChip = chipAll;

        tvStoriesHeader = findViewById(R.id.tvStoriesHeader);
        scrollStories = findViewById(R.id.scrollStories);
        layoutStoriesContainer = findViewById(R.id.layoutStoriesContainer);
        layoutStoresContainer = findViewById(R.id.layoutStoresContainer);
        tvEmptyStores = findViewById(R.id.tvEmptyStores);
    }

    private void setupListeners() {
        if (btnBack != null) btnBack.setOnClickListener(v -> finish());

        if (btnNotification != null) {
            btnNotification.setOnClickListener(v -> startActivity(new Intent(this, NotificationsActivity.class)));
        }

        if (edtSearch != null) {
            edtSearch.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderStores(); }
                @Override public void afterTextChanged(Editable s) {}
            });
        }

        BottomNavHelper.bind(this, BottomNavHelper.TAB_NONE);

        if (chipAll != null) chipAll.setOnClickListener(v -> {
            if (currentActiveChip != chipAll) {
                setActiveChip(chipAll);
                fetchRestaurantsFromBackend();
            }
        });
        if (chipOpen != null) chipOpen.setOnClickListener(v -> {
            setActiveChip(chipOpen);
            renderStores();
        });
        if (chipNearMe != null) chipNearMe.setOnClickListener(v -> {
            if (currentActiveChip != chipNearMe) {
                setActiveChip(chipNearMe);
                fetchRestaurantsFromBackend();
            }
        });
    }

    private void setActiveChip(TextView selectedChip) {
        if (selectedChip == null || selectedChip == currentActiveChip) return;

        if (currentActiveChip != null) {
            currentActiveChip.setBackgroundResource(R.drawable.bg_chip_inactive);
            currentActiveChip.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
            currentActiveChip.setTypeface(null, Typeface.NORMAL);
        }

        selectedChip.setBackgroundResource(R.drawable.bg_chip_active);
        selectedChip.setTextColor(ContextCompat.getColor(this, R.color.white));
        selectedChip.setTypeface(null, Typeface.BOLD);

        currentActiveChip = selectedChip;
    }

    private void fetchRestaurantsFromBackend() {
        String authHeader = ApiClient.getAuthHeader(this);
        boolean exploreMode = currentActiveChip == chipNearMe;
        Call<FollowingRestaurantsResponse> call = exploreMode
                ? ApiClient.getApiService().getStores(authHeader, null)
                : ApiClient.getApiService().getFollowingRestaurants(authHeader);

        call.enqueue(new Callback<FollowingRestaurantsResponse>() {
            @Override
            public void onResponse(@NonNull Call<FollowingRestaurantsResponse> call, @NonNull Response<FollowingRestaurantsResponse> response) {
                if (isFinishing()) return;
                if (response.isSuccessful() && response.body() != null && response.body().getData() != null) {
                    FollowingRestaurantsResponse.RestaurantData data = response.body().getData();
                    loadedStores.clear();
                    if (data.restaurants != null) loadedStores.addAll(data.restaurants);
                    loadedStories.clear();
                    if (data.stories != null) loadedStories.addAll(data.stories);

                    if (tvSummaryBadge != null) {
                        tvSummaryBadge.setText(data.newDishesSummary != null && !data.newDishesSummary.isEmpty()
                                ? data.newDishesSummary
                                : loadedStores.size() + " quán ăn");
                    }

                    int openCount = 0;
                    for (FollowingRestaurantsResponse.StoreItem item : loadedStores) {
                        if (item.isOpen) openCount++;
                    }
                    if (!exploreMode) {
                        if (chipAll != null) chipAll.setText("Đang theo dõi " + loadedStores.size());
                        if (chipOpen != null) chipOpen.setText("Đang mở cửa " + openCount);
                    }

                    renderStories();
                    renderStores();
                } else {
                    if (tvSummaryBadge != null) tvSummaryBadge.setText("Không thể tải danh sách quán");
                    Toast.makeText(FavoriteRestaurantsActivity.this, "Không thể tải danh sách quán - mã " + response.code(), Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<FollowingRestaurantsResponse> call, @NonNull Throwable t) {
                if (isFinishing()) return;
                if (tvSummaryBadge != null) tvSummaryBadge.setText("Lỗi kết nối");
                Toast.makeText(FavoriteRestaurantsActivity.this, "Lỗi kết nối máy chủ", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void setupStoryPicker() {
        storyImagePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.GetMultipleContents(),
                uris -> {
                    if (uris == null || uris.isEmpty()) return;
                    currentPickedStoryUris.clear();
                    for (Uri u : uris) {
                        if (currentPickedStoryUris.size() >= MAX_STORY_IMAGES) break;
                        currentPickedStoryUris.add(u);
                    }
                    if (uris.size() > MAX_STORY_IMAGES) {
                        Toast.makeText(this, "Mỗi lần đăng tối đa " + MAX_STORY_IMAGES + " ảnh, đã lấy " + MAX_STORY_IMAGES + " ảnh đầu", Toast.LENGTH_SHORT).show();
                    }
                    updateStoryPopupImagePreview();
                }
        );
    }

    private void updateStoryPopupImagePreview() {
        if (currentPickedStoryUris.isEmpty()) return;
        if (popupImgStoryPreview != null) {
            popupImgStoryPreview.setVisibility(View.VISIBLE);
            ImageOrientationHelper.loadLocalUri(this, popupImgStoryPreview, currentPickedStoryUris.get(0), 1200);
        }
        if (popupLayoutNoImage != null) {
            popupLayoutNoImage.setVisibility(View.GONE);
        }
        if (popupBtnChangePhoto != null) {
            popupBtnChangePhoto.setVisibility(View.VISIBLE);
            popupBtnChangePhoto.setText(currentPickedStoryUris.size() > 1 ? "Đổi ảnh (" + currentPickedStoryUris.size() + ")" : "Đổi ảnh");
        }
    }

    // Tạo story nay mở màn toàn màn hình kiểu Instagram; xong thì tải lại danh sách.
    private final ActivityResultLauncher<android.content.Intent> createStoryLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            r -> { if (r.getResultCode() == RESULT_OK) fetchRestaurantsFromBackend(); });

    private void showCreateStoryPopup() {
        if (ApiClient.getAuthHeader(this).isEmpty()) {
            Toast.makeText(this, "Vui lòng đăng nhập để đăng story", Toast.LENGTH_SHORT).show();
            return;
        }
        createStoryLauncher.launch(new android.content.Intent(this, CreateStoryActivity.class));
    }

    /** Bản popup cũ (BottomSheet), không còn được gọi. */
    private void showCreateStoryPopupLegacy() {
        String authHeader = ApiClient.getAuthHeader(this);
        if (authHeader.isEmpty()) {
            Toast.makeText(this, "Vui lòng đăng nhập để đăng story", Toast.LENGTH_SHORT).show();
            return;
        }

        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View sheetView = getLayoutInflater().inflate(R.layout.layout_dialog_create_story, null);
        dialog.setContentView(sheetView);

        currentPickedStoryUris.clear();
        currentSelectedMusic = "";

        ImageView btnClose = sheetView.findViewById(R.id.btnCloseCreateStory);
        FrameLayout containerImage = sheetView.findViewById(R.id.containerStoryImage);
        popupLayoutNoImage = sheetView.findViewById(R.id.layoutNoImage);
        popupImgStoryPreview = sheetView.findViewById(R.id.imgPickedStory);
        popupBtnChangePhoto = sheetView.findViewById(R.id.btnChangePhoto);

        View btnSelectMusic = sheetView.findViewById(R.id.btnSelectMusic);
        TextView tvSelectedMusic = sheetView.findViewById(R.id.tvSelectedMusic);
        EditText edtCaption = sheetView.findViewById(R.id.edtPopupStoryCaption);

        View btnSubmit = sheetView.findViewById(R.id.btnSubmitStoryPopup);
        ProgressBar pbSubmit = sheetView.findViewById(R.id.pbSubmitStory);
        TextView tvSubmitLabel = sheetView.findViewById(R.id.tvSubmitStoryLabel);

        if (btnClose != null) {
            btnClose.setOnClickListener(v -> dialog.dismiss());
        }

        View.OnClickListener pickClick = v -> {
            if (storyImagePickerLauncher != null) {
                storyImagePickerLauncher.launch("image/*");
            }
        };
        if (containerImage != null) containerImage.setOnClickListener(pickClick);
        if (popupLayoutNoImage != null) popupLayoutNoImage.setOnClickListener(pickClick);
        if (popupImgStoryPreview != null) popupImgStoryPreview.setOnClickListener(pickClick);
        if (popupBtnChangePhoto != null) popupBtnChangePhoto.setOnClickListener(pickClick);

        if (btnSelectMusic != null) {
            btnSelectMusic.setOnClickListener(v -> showMusicPickerDialog(tvSelectedMusic));
        }

        if (btnSubmit != null) {
            btnSubmit.setOnClickListener(v -> {
                if (currentPickedStoryUris.isEmpty()) {
                    Toast.makeText(this, "Vui lòng chọn ảnh cho story", Toast.LENGTH_SHORT).show();
                    return;
                }

                String rawCaption = edtCaption != null ? edtCaption.getText().toString().trim() : "";
                String finalCaption = rawCaption;
                if (!TextUtils.isEmpty(currentSelectedMusic) && !currentSelectedMusic.startsWith("🚫")) {
                    if (finalCaption.isEmpty()) {
                        finalCaption = currentSelectedMusic;
                    } else {
                        finalCaption = finalCaption + "\n" + currentSelectedMusic;
                    }
                }

                publishStoryFromPopup(authHeader, new ArrayList<>(currentPickedStoryUris), finalCaption, btnSubmit, pbSubmit, tvSubmitLabel, dialog);
            });
        }

        dialog.show();
    }

    private void showMusicPickerDialog(TextView tvSelectedMusic) {
        final String[] songs = new String[]{
                "🚫 Không dùng nhạc",
                "🎵 Airport Lounge - Kevin MacLeod",
                "🎵 Apero Hour - Kevin MacLeod",
                "🎵 As I Figure - Kevin MacLeod",
                "🎵 Awesome Call - Kevin MacLeod",
                "🎵 Backbay Lounge - Kevin MacLeod",
                "🎵 Bass Soli - Kevin MacLeod",
                "🎵 Bossa Antigua - Kevin MacLeod",
                "🎵 Cool Blast - Kevin MacLeod",
                "🎵 Cool Vibes - Kevin MacLeod",
                "🎵 Corncob - Kevin MacLeod",
                "✏️ Nhập tên bài hát khác..."
        };

        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View sheetView = getLayoutInflater().inflate(R.layout.layout_dialog_story_music, null);
        dialog.setContentView(sheetView);

        View btnClose = sheetView.findViewById(R.id.btnCloseMusicDialog);
        LinearLayout containerMusicList = sheetView.findViewById(R.id.containerMusicList);

        if (btnClose != null) btnClose.setOnClickListener(v -> dialog.dismiss());

        if (containerMusicList != null) {
            for (int i = 0; i < songs.length; i++) {
                final int which = i;
                final String songLabel = songs[i];
                TextView row = new TextView(this);
                row.setText(songLabel);
                row.setTextSize(14f);
                row.setPadding(dpToPx(14), dpToPx(12), dpToPx(14), dpToPx(12));
                boolean isSelected = songLabel.equals(currentSelectedMusic);
                row.setBackgroundResource(isSelected ? R.drawable.bg_chip_active : R.drawable.bg_favorite_search);
                row.setTextColor(ContextCompat.getColor(this, isSelected ? R.color.white : R.color.text_dark));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = dpToPx(8);
                row.setLayoutParams(lp);
                row.setClickable(true);
                row.setFocusable(true);

                row.setOnClickListener(v -> {
                    dialog.dismiss();
                    if (which == 0) {
                        currentSelectedMusic = "";
                        if (tvSelectedMusic != null) {
                            tvSelectedMusic.setText("Chọn bài hát cho story...");
                            tvSelectedMusic.setTextColor(ContextCompat.getColor(this, R.color.text_gray));
                        }
                    } else if (which == songs.length - 1) {
                        showCustomMusicInputDialog(tvSelectedMusic);
                    } else {
                        currentSelectedMusic = songLabel;
                        if (tvSelectedMusic != null) {
                            tvSelectedMusic.setText(currentSelectedMusic);
                            tvSelectedMusic.setTextColor(ContextCompat.getColor(this, R.color.primary));
                        }
                    }
                });
                containerMusicList.addView(row);
            }
        }

        dialog.show();
    }

    private void showCustomMusicInputDialog(TextView tvSelectedMusic) {
        final EditText input = new EditText(this);
        input.setHint("Ví dụ: 🎵 Bài Ca Món Ngon - Ca Sĩ...");
        input.setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12));

        new AlertDialog.Builder(this)
                .setTitle("Nhập tên bài hát")
                .setView(input)
                .setPositiveButton("Xác nhận", (dialog, which) -> {
                    String song = input.getText().toString().trim();
                    if (!song.isEmpty()) {
                        if (!song.startsWith("🎵")) {
                            song = "🎵 " + song;
                        }
                        currentSelectedMusic = song;
                        if (tvSelectedMusic != null) {
                            tvSelectedMusic.setText(currentSelectedMusic);
                            tvSelectedMusic.setTextColor(ContextCompat.getColor(this, R.color.primary));
                        }
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void publishStoryFromPopup(String authHeader, List<Uri> targetUris, String caption,
                                      View btnSubmit, ProgressBar pbSubmit, TextView tvSubmitLabel,
                                      BottomSheetDialog dialog) {
        if (pbSubmit != null) pbSubmit.setVisibility(View.VISIBLE);
        if (btnSubmit != null) btnSubmit.setEnabled(false);

        final String activeAuth = !TextUtils.isEmpty(authHeader) ? authHeader : ApiClient.getAuthHeader(this);
        uploadStoryImageAt(0, targetUris, new ArrayList<>(), activeAuth, caption, btnSubmit, pbSubmit, tvSubmitLabel, dialog);
    }

    private void uploadStoryImageAt(int index, List<Uri> uris, List<String> urls, String activeAuth, String caption,
                                    View btnSubmit, ProgressBar pbSubmit, TextView tvSubmitLabel,
                                    BottomSheetDialog dialog) {
        final int total = uris.size();
        if (tvSubmitLabel != null) tvSubmitLabel.setText("Đang tải ảnh " + (index + 1) + "/" + total + "...");
        final Uri targetUri = uris.get(index);
        final String displayName = resolveFileName(targetUri);

        ImageOrientationHelper.prepareUploadAsync(
                this,
                targetUri,
                "story_upload_",
                0,
                new ImageOrientationHelper.PrepareUploadCallback() {
                    @Override
                    public void onReady(ImageOrientationHelper.PreparedImage prepared, Bitmap previewBitmap) {
                        if (isFinishing() || isDestroyed()) {
                            ImageOrientationHelper.deleteQuietly(prepared.file);
                            return;
                        }

                        String fileName = ImageOrientationHelper.ensureExtensionMatchesMime(displayName, prepared.mimeType);
                        RequestBody requestFile = RequestBody.create(MediaType.parse(prepared.mimeType), prepared.file);
                        MultipartBody.Part filePart = MultipartBody.Part.createFormData("file", fileName, requestFile);

                        ApiClient.getApiService().uploadSingleImage(activeAuth, filePart).enqueue(new Callback<UploadResponse>() {
                            @Override
                            public void onResponse(@NonNull Call<UploadResponse> call, @NonNull Response<UploadResponse> response) {
                                ImageOrientationHelper.deleteQuietly(prepared.file);
                                if (response.isSuccessful() && response.body() != null && response.body().data != null) {
                                    String uploadedUrl = !TextUtils.isEmpty(response.body().data.url)
                                            ? response.body().data.url
                                            : response.body().data.fullUrl;
                                    if (!TextUtils.isEmpty(uploadedUrl)) {
                                        urls.add(uploadedUrl);
                                        if (index + 1 < total) {
                                            uploadStoryImageAt(index + 1, uris, urls, activeAuth, caption, btnSubmit, pbSubmit, tvSubmitLabel, dialog);
                                        } else {
                                            // Đăng từ ảnh cuối về ảnh đầu để ảnh đầu hiện đầu tiên trong trình xem story.
                                            createStoryFromPopup(activeAuth, urls, urls.size() - 1, 0, caption, btnSubmit, pbSubmit, tvSubmitLabel, dialog);
                                        }
                                        return;
                                    }
                                }
                                resetPopupSubmit(btnSubmit, pbSubmit, tvSubmitLabel);
                                String errMsg = "mã " + response.code();
                                try {
                                    if (response.errorBody() != null) {
                                        String b = response.errorBody().string();
                                        String m = com.example.dishcision.network.ProfileSyncHelper.extractJsonField(b, "message");
                                        if (m != null && !m.isEmpty()) errMsg = m;
                                    }
                                } catch (Exception ignored) {}
                                Toast.makeText(FavoriteRestaurantsActivity.this, "Tải ảnh " + (index + 1) + " thất bại - " + errMsg, Toast.LENGTH_SHORT).show();
                            }

                            @Override
                            public void onFailure(@NonNull Call<UploadResponse> call, @NonNull Throwable t) {
                                ImageOrientationHelper.deleteQuietly(prepared.file);
                                resetPopupSubmit(btnSubmit, pbSubmit, tvSubmitLabel);
                                Toast.makeText(FavoriteRestaurantsActivity.this, "Lỗi tải ảnh: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                            }
                        });
                    }

                    @Override
                    public void onError(Exception error) {
                        resetPopupSubmit(btnSubmit, pbSubmit, tvSubmitLabel);
                        Toast.makeText(FavoriteRestaurantsActivity.this, "Không thể xử lý ảnh đã chọn: " + (error != null ? error.getMessage() : ""), Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    private void createStoryFromPopup(String authHeader, List<String> urls, int urlIndex, int postedCount, String caption,
                                      View btnSubmit, ProgressBar pbSubmit, TextView tvSubmitLabel,
                                      BottomSheetDialog dialog) {
        final int total = urls.size();
        if (tvSubmitLabel != null) tvSubmitLabel.setText("Đang đăng story " + (postedCount + 1) + "/" + total + "...");

        ApiClient.getApiService().createStory(authHeader, new CreateStoryRequest(urls.get(urlIndex), caption))
                .enqueue(new Callback<CreateStoryResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<CreateStoryResponse> call, @NonNull Response<CreateStoryResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            if (urlIndex > 0) {
                                createStoryFromPopup(authHeader, urls, urlIndex - 1, postedCount + 1, caption, btnSubmit, pbSubmit, tvSubmitLabel, dialog);
                                return;
                            }
                            resetPopupSubmit(btnSubmit, pbSubmit, tvSubmitLabel);
                            Toast.makeText(FavoriteRestaurantsActivity.this, "Đăng story thành công!", Toast.LENGTH_SHORT).show();
                            if (dialog != null && dialog.isShowing()) {
                                dialog.dismiss();
                            }
                            fetchRestaurantsFromBackend();
                        } else {
                            resetPopupSubmit(btnSubmit, pbSubmit, tvSubmitLabel);
                            String errMsg = "mã " + response.code();
                            try {
                                if (response.errorBody() != null) {
                                    String b = response.errorBody().string();
                                    String m = com.example.dishcision.network.ProfileSyncHelper.extractJsonField(b, "message");
                                    if (m != null && !m.isEmpty()) errMsg = m;
                                }
                            } catch (Exception ignored) {}
                            Toast.makeText(FavoriteRestaurantsActivity.this,
                                    "Đăng story thất bại - " + errMsg + (postedCount > 0 ? ", đã đăng " + postedCount + "/" + total + " ảnh" : ""),
                                    Toast.LENGTH_SHORT).show();
                            if (postedCount > 0) fetchRestaurantsFromBackend();
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<CreateStoryResponse> call, @NonNull Throwable t) {
                        resetPopupSubmit(btnSubmit, pbSubmit, tvSubmitLabel);
                        Toast.makeText(FavoriteRestaurantsActivity.this, "Lỗi kết nối: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void resetPopupSubmit(View btnSubmit, ProgressBar pbSubmit, TextView tvSubmitLabel) {
        if (pbSubmit != null) pbSubmit.setVisibility(View.GONE);
        if (tvSubmitLabel != null) tvSubmitLabel.setText("Đăng Story");
        if (btnSubmit != null) btnSubmit.setEnabled(true);
    }

    private String resolveFileName(Uri uri) {
        String result = null;
        try (Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) result = cursor.getString(idx);
            }
        } catch (Exception ignored) {}
        return (result != null && !result.trim().isEmpty()) ? result.trim() : "story.jpg";
    }

    private void renderStories() {
        if (layoutStoriesContainer == null) return;
        layoutStoriesContainer.removeAllViews();

        Map<Integer, FollowingRestaurantsResponse.StoryItem> distinctByStore = new LinkedHashMap<>();
        for (FollowingRestaurantsResponse.StoryItem st : loadedStories) {
            if (st.userId > 0 && !distinctByStore.containsKey(st.userId)) {
                distinctByStore.put(st.userId, st);
            }
        }

        TokenManager tm = new TokenManager(this);
        int currentUserId = tm.getUserId();
        FollowingRestaurantsResponse.StoryItem myStory = currentUserId > 0 ? distinctByStore.remove(currentUserId) : null;

        // Luôn hiển thị thanh story để người dùng có thể bấm "Thêm story"
        if (tvStoriesHeader != null) tvStoriesHeader.setVisibility(View.VISIBLE);
        if (scrollStories != null) scrollStories.setVisibility(View.VISIBLE);

        int pad = dpToPx(3);

        // 1. NÚT STORY CỦA BẠN / THÊM STORY (Nằm đầu tiên)
        LinearLayout addCol = new LinearLayout(this);
        LinearLayout.LayoutParams addColParams = new LinearLayout.LayoutParams(dpToPx(72), LinearLayout.LayoutParams.WRAP_CONTENT);
        addCol.setLayoutParams(addColParams);
        addCol.setOrientation(LinearLayout.VERTICAL);
        addCol.setGravity(Gravity.CENTER_HORIZONTAL);
        addCol.setClickable(true);
        addCol.setFocusable(true);

        RelativeLayout addRing = new RelativeLayout(this);
        addRing.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(60), dpToPx(60)));
        addRing.setBackgroundResource(myStory != null ? R.drawable.bg_story_ring : R.drawable.bg_add_story_ring);
        addRing.setPadding(pad, pad, pad, pad);

        ImageView addAvatar = new ImageView(this);
        addAvatar.setLayoutParams(new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        addAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addAvatar.setImageResource(R.drawable.ic_profile);
        if (myStory != null && myStory.avatarUrl != null && !myStory.avatarUrl.isEmpty()) {
            ImageLoader.loadAvatar(addAvatar, myStory.avatarUrl);
        }
        addRing.addView(addAvatar);

        // Huy hiệu (+) ở góc dưới phải của avatar
        int badgeSize = dpToPx(20);
        RelativeLayout.LayoutParams badgeParams = new RelativeLayout.LayoutParams(badgeSize, badgeSize);
        badgeParams.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        badgeParams.addRule(RelativeLayout.ALIGN_PARENT_END);
        FrameLayout badgeContainer = new FrameLayout(this);
        badgeContainer.setLayoutParams(badgeParams);
        badgeContainer.setBackgroundResource(R.drawable.bg_add_story_badge);
        badgeContainer.setClickable(true);
        badgeContainer.setFocusable(true);

        ImageView plusIcon = new ImageView(this);
        FrameLayout.LayoutParams iconParams = new FrameLayout.LayoutParams(dpToPx(12), dpToPx(12));
        iconParams.gravity = Gravity.CENTER;
        plusIcon.setLayoutParams(iconParams);
        plusIcon.setImageResource(R.drawable.ic_add);
        plusIcon.setColorFilter(ContextCompat.getColor(this, R.color.white));
        badgeContainer.addView(plusIcon);
        badgeContainer.setOnClickListener(v -> showCreateStoryPopup());
        addRing.addView(badgeContainer);

        TextView tvAddLabel = new TextView(this);
        LinearLayout.LayoutParams addLabelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        addLabelParams.topMargin = dpToPx(6);
        tvAddLabel.setLayoutParams(addLabelParams);
        tvAddLabel.setMaxLines(1);
        tvAddLabel.setEllipsize(TextUtils.TruncateAt.END);
        tvAddLabel.setText(myStory != null ? "Story của bạn" : "Thêm story");
        tvAddLabel.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
        tvAddLabel.setTextSize(12f);
        tvAddLabel.setTypeface(null, Typeface.BOLD);

        addCol.addView(addRing);
        addCol.addView(tvAddLabel);

        if (myStory != null) {
            final FollowingRestaurantsResponse.StoryItem finalMyStory = myStory;
            View.OnClickListener openMyStory = v -> {
                Intent intent = new Intent(FavoriteRestaurantsActivity.this, StoryActivity.class);
                intent.putExtra(StoryActivity.EXTRA_USER_ID, finalMyStory.userId);
                intent.putExtra(StoryActivity.EXTRA_STORE_NAME, finalMyStory.storeName != null ? finalMyStory.storeName : "Story của bạn");
                startActivity(intent);
            };
            addRing.setOnClickListener(openMyStory);
            tvAddLabel.setOnClickListener(openMyStory);
        } else {
            addRing.setOnClickListener(v -> showCreateStoryPopup());
            tvAddLabel.setOnClickListener(v -> showCreateStoryPopup());
        }

        layoutStoriesContainer.addView(addCol);

        // 2. CÁC STORY HIỆN CÓ CỦA CÁC QUÁN
        for (FollowingRestaurantsResponse.StoryItem st : distinctByStore.values()) {
            LinearLayout col = new LinearLayout(this);
            LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(dpToPx(72), LinearLayout.LayoutParams.WRAP_CONTENT);
            colParams.setMarginStart(dpToPx(10));
            col.setLayoutParams(colParams);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setClickable(true);
            col.setFocusable(true);

            RelativeLayout ring = new RelativeLayout(this);
            ring.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(60), dpToPx(60)));
            ring.setBackgroundResource(R.drawable.bg_story_ring);
            ring.setPadding(pad, pad, pad, pad);

            ImageView avatar = new ImageView(this);
            avatar.setLayoutParams(new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
            avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            avatar.setImageResource(R.drawable.logo);
            if (st.avatarUrl != null && !st.avatarUrl.isEmpty()) {
                ImageLoader.loadAvatar(avatar, st.avatarUrl);
            }
            ring.addView(avatar);

            TextView tvName = new TextView(this);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nameParams.topMargin = dpToPx(6);
            tvName.setLayoutParams(nameParams);
            tvName.setMaxLines(1);
            tvName.setEllipsize(TextUtils.TruncateAt.END);
            tvName.setText(st.storeName != null ? st.storeName : "");
            tvName.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
            tvName.setTextSize(12f);

            col.addView(ring);
            col.addView(tvName);
            col.setOnClickListener(v -> {
                Intent intent = new Intent(this, StoryActivity.class);
                intent.putExtra(StoryActivity.EXTRA_USER_ID, st.userId);
                intent.putExtra(StoryActivity.EXTRA_STORE_NAME, st.storeName);
                startActivity(intent);
            });
            layoutStoriesContainer.addView(col);
        }
    }

    private void renderStores() {
        if (layoutStoresContainer == null) return;
        layoutStoresContainer.removeAllViews();

        String query = edtSearch != null ? edtSearch.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
        boolean onlyOpen = currentActiveChip == chipOpen;

        List<FollowingRestaurantsResponse.StoreItem> filtered = new ArrayList<>();
        for (FollowingRestaurantsResponse.StoreItem store : loadedStores) {
            if (onlyOpen && !store.isOpen) continue;
            if (!query.isEmpty()) {
                String haystack = ((store.name != null ? store.name : "") + " " +
                        (store.address != null ? store.address : "") + " " +
                        (store.highlightDish != null ? store.highlightDish : "")).toLowerCase(Locale.ROOT);
                if (!haystack.contains(query)) continue;
            }
            filtered.add(store);
        }

        if (filtered.isEmpty()) {
            if (tvEmptyStores != null) {
                if (loadedStores.isEmpty() && currentActiveChip != chipNearMe) {
                    tvEmptyStores.setText("Bạn chưa theo dõi quán ăn nào.\nChạm \"Khám phá quán\" ở trên để tìm quán mới!");
                } else {
                    tvEmptyStores.setText("Không tìm thấy quán ăn phù hợp.");
                }
                tvEmptyStores.setVisibility(View.VISIBLE);
            }
            return;
        }

        if (tvEmptyStores != null) tvEmptyStores.setVisibility(View.GONE);

        for (int i = 0; i < filtered.size(); i++) {
            layoutStoresContainer.addView(buildStoreCard(filtered.get(i), i > 0));
        }
    }

    private View buildStoreCard(FollowingRestaurantsResponse.StoreItem store, boolean topMargin) {
        LinearLayout card = new LinearLayout(this);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (topMargin) cardParams.topMargin = dpToPx(16);
        card.setLayoutParams(cardParams);
        card.setBackgroundResource(R.drawable.bg_card);
        card.setOrientation(LinearLayout.VERTICAL);

        RelativeLayout imageBox = new RelativeLayout(this);
        imageBox.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(200)));

        ImageView imgCover = new ImageView(this);
        imgCover.setLayoutParams(new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        imgCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        imgCover.setImageResource(R.drawable.logo);
        String coverSrc = (store.coverUrl != null && !store.coverUrl.isEmpty()) ? store.coverUrl : store.avatarUrl;
        if (coverSrc != null && !coverSrc.isEmpty()) {
            ImageLoader.loadImage(imgCover, coverSrc);
        }
        imageBox.addView(imgCover);

        LinearLayout badgesRow = new LinearLayout(this);
        RelativeLayout.LayoutParams badgesParams = new RelativeLayout.LayoutParams(
                RelativeLayout.LayoutParams.WRAP_CONTENT, RelativeLayout.LayoutParams.WRAP_CONTENT);
        badgesParams.addRule(RelativeLayout.ALIGN_PARENT_START);
        badgesParams.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        int m12 = dpToPx(12);
        badgesParams.setMargins(m12, m12, m12, m12);
        badgesRow.setLayoutParams(badgesParams);
        badgesRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView tvStatus = new TextView(this);
        tvStatus.setBackgroundResource(R.drawable.bg_badge_verified);
        tvStatus.setPadding(dpToPx(10), dpToPx(5), dpToPx(10), dpToPx(5));
        tvStatus.setText(store.isOpen ? "Đang mở cửa" : "Đã đóng cửa");
        tvStatus.setTextColor(Color.parseColor(store.isOpen ? "#0A8050" : "#6B7280"));
        tvStatus.setTextSize(12f);
        tvStatus.setTypeface(null, Typeface.BOLD);
        badgesRow.addView(tvStatus);

        if (store.openHours != null && !store.openHours.isEmpty()) {
            TextView tvHours = new TextView(this);
            LinearLayout.LayoutParams hrsParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hrsParams.setMarginStart(dpToPx(8));
            tvHours.setLayoutParams(hrsParams);
            tvHours.setBackgroundResource(R.drawable.bg_badge_rating);
            tvHours.setPadding(dpToPx(10), dpToPx(5), dpToPx(10), dpToPx(5));
            tvHours.setText(store.openHours);
            tvHours.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
            tvHours.setTextSize(12f);
            tvHours.setTypeface(null, Typeface.BOLD);
            badgesRow.addView(tvHours);
        }

        if (store.rating > 0) {
            LinearLayout ratingPill = new LinearLayout(this);
            LinearLayout.LayoutParams rpParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rpParams.setMarginStart(dpToPx(8));
            ratingPill.setLayoutParams(rpParams);
            ratingPill.setBackgroundResource(R.drawable.bg_badge_rating);
            ratingPill.setGravity(Gravity.CENTER_VERTICAL);
            ratingPill.setPadding(dpToPx(8), dpToPx(5), dpToPx(8), dpToPx(5));

            ImageView star = new ImageView(this);
            star.setLayoutParams(new LinearLayout.LayoutParams(dpToPx(14), dpToPx(14)));
            star.setImageResource(R.drawable.ic_star);

            TextView tvRating = new TextView(this);
            LinearLayout.LayoutParams trParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            trParams.setMarginStart(dpToPx(4));
            tvRating.setLayoutParams(trParams);
            tvRating.setText(String.format(Locale.US, "%.1f • %d đánh giá", store.rating, store.reviewsCount));
            tvRating.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
            tvRating.setTextSize(12f);
            tvRating.setTypeface(null, Typeface.BOLD);

            ratingPill.addView(star);
            ratingPill.addView(tvRating);
            badgesRow.addView(ratingPill);
        }

        imageBox.addView(badgesRow);
        card.addView(imageBox);

        LinearLayout infoBody = new LinearLayout(this);
        infoBody.setOrientation(LinearLayout.VERTICAL);
        int p16 = dpToPx(16);
        infoBody.setPadding(p16, p16, p16, p16);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvName = new TextView(this);
        tvName.setText(store.name != null ? store.name : "");
        tvName.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
        tvName.setTextSize(18f);
        tvName.setTypeface(null, Typeface.BOLD);

        ImageView verified = new ImageView(this);
        LinearLayout.LayoutParams vParams = new LinearLayout.LayoutParams(dpToPx(18), dpToPx(18));
        vParams.setMarginStart(dpToPx(6));
        verified.setLayoutParams(vParams);
        verified.setImageResource(R.drawable.ic_verified);

        titleRow.addView(tvName);
        titleRow.addView(verified);
        infoBody.addView(titleRow);

        if (store.address != null && !store.address.isEmpty()) {
            TextView tvAddr = new TextView(this);
            LinearLayout.LayoutParams aParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            aParams.topMargin = dpToPx(4);
            tvAddr.setLayoutParams(aParams);
            tvAddr.setText("" + store.address);
            tvAddr.setTextColor(ContextCompat.getColor(this, R.color.text_gray));
            tvAddr.setTextSize(13f);
            infoBody.addView(tvAddr);
        }

        if (store.highlightDish != null && !store.highlightDish.isEmpty()) {
            TextView tvHighlight = new TextView(this);
            LinearLayout.LayoutParams hParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hParams.topMargin = dpToPx(4);
            tvHighlight.setLayoutParams(hParams);
            String priceSuffix = (store.dishPrice != null && !store.dishPrice.isEmpty()) ? " • " + store.dishPrice : "";
            tvHighlight.setText("Món nổi bật: " + store.highlightDish + priceSuffix);
            tvHighlight.setTextColor(ContextCompat.getColor(this, R.color.primary));
            tvHighlight.setTextSize(12f);
            infoBody.addView(tvHighlight);
        }

        LinearLayout actionsRow = new LinearLayout(this);
        LinearLayout.LayoutParams arParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(44));
        arParams.topMargin = dpToPx(16);
        actionsRow.setLayoutParams(arParams);
        actionsRow.setGravity(Gravity.CENTER_VERTICAL);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView btnFollow = new TextView(this);
        LinearLayout.LayoutParams bfParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        bfParams.setMarginEnd(dpToPx(6));
        btnFollow.setLayoutParams(bfParams);
        btnFollow.setBackgroundResource(R.drawable.bg_chip_inactive);
        btnFollow.setClickable(true);
        btnFollow.setFocusable(true);
        btnFollow.setGravity(Gravity.CENTER);
        btnFollow.setText(store.isFollowing ? "Đang theo dõi" : "+ Theo dõi");
        btnFollow.setTextColor(ContextCompat.getColor(this, R.color.text_dark));
        btnFollow.setTextSize(13f);
        btnFollow.setTypeface(null, Typeface.BOLD);
        btnFollow.setOnClickListener(v -> toggleFollowStore(store, btnFollow));

        LinearLayout btnMenu = new LinearLayout(this);
        LinearLayout.LayoutParams bmParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
        bmParams.setMarginStart(dpToPx(6));
        bmParams.setMarginEnd(dpToPx(6));
        btnMenu.setLayoutParams(bmParams);
        btnMenu.setBackgroundResource(R.drawable.bg_button_primary);
        btnMenu.setClickable(true);
        btnMenu.setFocusable(true);
        btnMenu.setGravity(Gravity.CENTER);

        TextView tvMenuLabel = new TextView(this);
        tvMenuLabel.setText("🍴 Xem menu");
        tvMenuLabel.setTextColor(ContextCompat.getColor(this, R.color.white));
        tvMenuLabel.setTextSize(14f);
        tvMenuLabel.setTypeface(null, Typeface.BOLD);
        btnMenu.addView(tvMenuLabel);
        btnMenu.setOnClickListener(v -> StoreMenuBottomSheetHelper.showByStoreId(this, store.id, store.name));

        RelativeLayout btnShare = new RelativeLayout(this);
        LinearLayout.LayoutParams bsParams = new LinearLayout.LayoutParams(dpToPx(44), LinearLayout.LayoutParams.MATCH_PARENT);
        bsParams.setMarginStart(dpToPx(6));
        btnShare.setLayoutParams(bsParams);
        btnShare.setBackgroundResource(R.drawable.bg_chip_inactive);
        btnShare.setClickable(true);
        btnShare.setFocusable(true);

        ImageView shareIcon = new ImageView(this);
        RelativeLayout.LayoutParams siParams = new RelativeLayout.LayoutParams(dpToPx(20), dpToPx(20));
        siParams.addRule(RelativeLayout.CENTER_IN_PARENT);
        shareIcon.setLayoutParams(siParams);
        shareIcon.setImageResource(R.drawable.ic_share);
        btnShare.addView(shareIcon);
        btnShare.setOnClickListener(v -> shareStore(store));

        actionsRow.addView(btnFollow);
        actionsRow.addView(btnMenu);
        actionsRow.addView(btnShare);
        infoBody.addView(actionsRow);

        card.addView(infoBody);

        View.OnClickListener openDetail = v -> {
            Intent intent = new Intent(this, StoreDetailActivity.class);
            intent.putExtra("STORE_ID", store.id);
            intent.putExtra("STORE_NAME", store.name);
            startActivity(intent);
        };
        imageBox.setOnClickListener(openDetail);
        titleRow.setOnClickListener(openDetail);

        return card;
    }

    private void toggleFollowStore(FollowingRestaurantsResponse.StoreItem store, TextView btnFollow) {
        String authHeader = ApiClient.getAuthHeader(this);
        if (authHeader.isEmpty()) {
            Toast.makeText(this, "Vui lòng đăng nhập để theo dõi quán ăn", Toast.LENGTH_SHORT).show();
            return;
        }

        btnFollow.setEnabled(false);
        Call<AuthResponse> call = store.isFollowing
                ? ApiClient.getApiService().unfollowUser(authHeader, String.valueOf(store.id))
                : ApiClient.getApiService().followUser(authHeader, String.valueOf(store.id));

        call.enqueue(new Callback<AuthResponse>() {
            @Override
            public void onResponse(@NonNull Call<AuthResponse> call, @NonNull Response<AuthResponse> response) {
                btnFollow.setEnabled(true);
                if (response.isSuccessful()) {
                    store.isFollowing = !store.isFollowing;
                    btnFollow.setText(store.isFollowing ? "Đang theo dõi" : "+ Theo dõi");
                    Toast.makeText(FavoriteRestaurantsActivity.this,
                            store.isFollowing ? "Đã theo dõi " + store.name : "Đã bỏ theo dõi " + store.name,
                            Toast.LENGTH_SHORT).show();
                    if (!store.isFollowing && currentActiveChip != chipNearMe) {
                        fetchRestaurantsFromBackend();
                    }
                } else {
                    Toast.makeText(FavoriteRestaurantsActivity.this, "Không thể cập nhật trạng thái theo dõi", Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(@NonNull Call<AuthResponse> call, @NonNull Throwable t) {
                btnFollow.setEnabled(true);
                Toast.makeText(FavoriteRestaurantsActivity.this, "Lỗi kết nối máy chủ", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void shareStore(FollowingRestaurantsResponse.StoreItem store) {
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        String body = (store.name != null ? store.name : "Quán ăn trên Dishcision")
                + (store.address != null && !store.address.isEmpty() ? " - " + store.address : "")
                + "\nhttps://dishcision.duckdns.org/stores/" + store.id;
        shareIntent.putExtra(Intent.EXTRA_TEXT, body);
        startActivity(Intent.createChooser(shareIntent, "Chia sẻ quán ăn"));
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }
}
