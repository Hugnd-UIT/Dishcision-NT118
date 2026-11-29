package com.example.dishcision;

import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.dishcision.network.ApiClient;
import com.example.dishcision.network.CreateStoryRequest;
import com.example.dishcision.network.CreateStoryResponse;
import com.example.dishcision.network.ImageOrientationHelper;
import com.example.dishcision.network.UploadResponse;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Tạo story kiểu Instagram: toàn màn hình, khung 9:16, kẹp/kéo ảnh, chú thích đè lên ảnh. */
public class CreateStoryActivity extends AppCompatActivity {

    private ImageView btnBack;
    private TextView btnPickPhoto;
    private StoryCanvasView imgStoryPreview;
    private View layoutEmptyPreview;
    private EditText edtStoryCaption;
    private RelativeLayout btnShareStory;
    private TextView tvShareStoryLabel;
    private TextView tvPhotoCounter;
    private TextView btnSelectMusic;
    private String selectedMusic = "";
    private HorizontalScrollView scrollThumbs;
    private LinearLayout layoutThumbs;

    private static final int MAX_STORY_IMAGES = 5;
    private static final int OUT_W = 1080, OUT_H = 1920;
    private ActivityResultLauncher<String> imagePickerLauncher;
    private final List<Uri> selectedUris = new ArrayList<>();
    private final List<float[]> editStates = new ArrayList<>(); // null = chưa chỉnh
    private final List<String> uploadedUrls = new ArrayList<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private int currentIndex = 0;
    private int loadedIndex = -1;
    private int loadToken = 0;
    private int canvasWidthAtEdit = 0;
    private boolean isSubmitting = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_create_story);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main_create_story), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        ApiClient.init(this);
        initViews();
        setupImagePicker();
        setupListeners();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        io.shutdownNow();
    }

    private void initViews() {
        btnBack = findViewById(R.id.btnBack);
        btnPickPhoto = findViewById(R.id.btnPickPhoto);
        imgStoryPreview = findViewById(R.id.imgStoryPreview);
        layoutEmptyPreview = findViewById(R.id.layoutEmptyPreview);
        edtStoryCaption = findViewById(R.id.edtStoryCaption);
        btnShareStory = findViewById(R.id.btnShareStory);
        tvShareStoryLabel = findViewById(R.id.tvShareStoryLabel);
        tvPhotoCounter = findViewById(R.id.tvPhotoCounter);
        btnSelectMusic = findViewById(R.id.btnSelectMusic);
        scrollThumbs = findViewById(R.id.scrollThumbs);
        layoutThumbs = findViewById(R.id.layoutThumbs);
    }

    private void setupImagePicker() {
        imagePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.GetMultipleContents(),
                uris -> {
                    if (uris == null || uris.isEmpty()) return;
                    saveCurrentEdit();
                    boolean wasEmpty = selectedUris.isEmpty();
                    boolean truncated = false;
                    for (Uri u : uris) {
                        if (selectedUris.size() >= MAX_STORY_IMAGES) { truncated = true; break; }
                        if (selectedUris.contains(u)) continue;
                        selectedUris.add(u);
                        editStates.add(null);
                    }
                    if (truncated) {
                        Toast.makeText(this, "Mỗi story tối đa " + MAX_STORY_IMAGES + " ảnh", Toast.LENGTH_SHORT).show();
                    }
                    if (wasEmpty) currentIndex = 0;
                    showPhoto(currentIndex);
                }
        );
    }

    private void saveCurrentEdit() {
        // loadedIndex: chỉ lưu khi khung đang thật sự hiển thị ảnh currentIndex (tránh ghi nhầm khi ảnh mới chưa tải xong)
        if (loadedIndex == currentIndex && currentIndex < editStates.size() && imgStoryPreview.isEdited()) {
            editStates.set(currentIndex, imgStoryPreview.getState());
            canvasWidthAtEdit = imgStoryPreview.getWidth();
        }
    }

    private void showPhoto(int index) {
        if (index < 0 || index >= selectedUris.size()) return;
        currentIndex = index;
        loadedIndex = -1;
        final int token = ++loadToken;
        final Uri uri = selectedUris.get(index);
        final float[] state = editStates.get(index);
        io.execute(() -> {
            Bitmap bmp = ImageOrientationHelper.decodeSampledAndOrientedBitmap(this, uri, 1600);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || token != loadToken) return;
                if (bmp == null) {
                    Toast.makeText(this, "Không đọc được ảnh đã chọn", Toast.LENGTH_SHORT).show();
                    return;
                }
                imgStoryPreview.setPhoto(bmp, state);
                loadedIndex = index;
            });
        });
        refreshPhotoUi();
    }

    /** Cập nhật dải ảnh nhỏ, nhãn đếm và chữ nút chọn ảnh. */
    private void refreshPhotoUi() {
        boolean has = !selectedUris.isEmpty();
        layoutEmptyPreview.setVisibility(has ? View.GONE : View.VISIBLE);
        btnPickPhoto.setText(has ? "Thêm ảnh" : "Chọn ảnh");
        btnPickPhoto.setVisibility(selectedUris.size() >= MAX_STORY_IMAGES ? View.GONE : View.VISIBLE);
        tvPhotoCounter.setVisibility(selectedUris.size() > 1 ? View.VISIBLE : View.GONE);
        tvPhotoCounter.setText((currentIndex + 1) + " / " + selectedUris.size());
        scrollThumbs.setVisibility(selectedUris.size() > 1 ? View.VISIBLE : View.GONE);
        layoutThumbs.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int size = (int) (56 * d);
        for (int i = 0; i < selectedUris.size(); i++) {
            final int idx = i;
            FrameLayout cell = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd((int) (8 * d));
            cell.setLayoutParams(lp);
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(10 * d);
            ring.setStroke((int) (2 * d), i == currentIndex ? 0xFFFF5A36 : 0x33FFFFFF);
            cell.setBackground(ring);
            int pad = (int) (3 * d);
            cell.setPadding(pad, pad, pad, pad);

            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            GradientDrawable clip = new GradientDrawable();
            clip.setCornerRadius(8 * d);
            iv.setBackground(clip);
            cell.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            ImageOrientationHelper.loadLocalUri(this, iv, selectedUris.get(i), 200);

            cell.setOnClickListener(v -> {
                if (isSubmitting || idx == currentIndex) return;
                saveCurrentEdit();
                showPhoto(idx);
            });

            if (i == currentIndex) {
                TextView x = new TextView(this);
                x.setText("✕");
                x.setTextColor(0xFFFFFFFF);
                x.setTextSize(10);
                x.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(0xCC000000);
                x.setBackground(bg);
                x.setOnClickListener(v -> removePhoto(idx));
                cell.addView(x, new FrameLayout.LayoutParams((int) (20 * d), (int) (20 * d), Gravity.TOP | Gravity.END));
            }
            layoutThumbs.addView(cell);
        }
    }

    private void removePhoto(int idx) {
        if (isSubmitting) return;
        selectedUris.remove(idx);
        editStates.remove(idx);
        if (selectedUris.isEmpty()) {
            currentIndex = 0;
            loadToken++;
            imgStoryPreview.setPhoto(null, null);
            refreshPhotoUi();
        } else {
            currentIndex = Math.min(idx, selectedUris.size() - 1);
            showPhoto(currentIndex);
        }
    }

    private void setupListeners() {
        btnBack.setOnClickListener(v -> finish());

        View.OnClickListener pickPhotoClick = v -> {
            if (!isSubmitting) {
                imagePickerLauncher.launch("image/*");
            }
        };
        btnPickPhoto.setOnClickListener(pickPhotoClick);
        layoutEmptyPreview.setOnClickListener(pickPhotoClick);
        btnShareStory.setOnClickListener(v -> publishStory());
        btnSelectMusic.setOnClickListener(v -> showMusicPicker());
    }

    private static final String[] SONGS = {
            "🎵 Airport Lounge - Kevin MacLeod",
            "🎵 Apero Hour - Kevin MacLeod",
            "🎵 As I Figure - Kevin MacLeod",
            "🎵 Awesome Call - Kevin MacLeod",
            "🎵 Backbay Lounge - Kevin MacLeod",
            "🎵 Bass Soli - Kevin MacLeod",
            "🎵 Bossa Antigua - Kevin MacLeod",
            "🎵 Cool Blast - Kevin MacLeod",
            "🎵 Cool Vibes - Kevin MacLeod",
            "🎵 Corncob - Kevin MacLeod"
    };

    // Nhạc hiện chỉ là chữ nối vào chú thích (giống bản popup cũ), chưa phát âm thanh.
    private void showMusicPicker() {
        if (isSubmitting) return;
        final List<String> items = new ArrayList<>();
        items.add("🚫 Không dùng nhạc");
        for (String s : SONGS) items.add(s);
        items.add("✏️ Nhập tên bài hát khác...");
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Chọn nhạc cho story")
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which == 0) setMusic("");
                    else if (which == items.size() - 1) askCustomMusic();
                    else setMusic(items.get(which));
                })
                .show();
    }

    private void askCustomMusic() {
        final EditText input = new EditText(this);
        input.setHint("Ví dụ: Bài Ca Món Ngon - Ca Sĩ");
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Nhập tên bài hát")
                .setView(input)
                .setPositiveButton("Xác nhận", (d, w) -> {
                    String song = input.getText().toString().trim();
                    if (!song.isEmpty()) setMusic(song.startsWith("🎵") ? song : "🎵 " + song);
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void setMusic(String music) {
        selectedMusic = music;
        btnSelectMusic.setText(music.isEmpty() ? "🎵  Thêm nhạc cho story" : music);
        btnSelectMusic.setTextColor(music.isEmpty() ? 0xFFE0E0E0 : 0xFFFF8A65);
    }

    private void publishStory() {
        if (isSubmitting) return;

        String authHeader = ApiClient.getAuthHeader(this);
        if (authHeader.isEmpty()) {
            Toast.makeText(this, "Vui lòng đăng nhập để đăng story", Toast.LENGTH_SHORT).show();
            return;
        }

        if (selectedUris.isEmpty()) {
            Toast.makeText(this, "Vui lòng chọn ảnh cho story", Toast.LENGTH_SHORT).show();
            return;
        }

        saveCurrentEdit();
        String caption = edtStoryCaption.getText().toString().trim();
        if (!selectedMusic.isEmpty()) caption = caption.isEmpty() ? selectedMusic : caption + "\n" + selectedMusic;
        uploadedUrls.clear();
        uploadAt(0, authHeader, caption);
    }

    private void uploadAt(int index, String authHeader, String caption) {
        final int total = selectedUris.size();
        setSubmitting(true, "Đang tải ảnh " + (index + 1) + "/" + total + "...");
        final Uri targetUri = selectedUris.get(index);
        final float[] state = editStates.get(index);

        if (state != null && canvasWidthAtEdit > 0) {
            // Ảnh đã kẹp/kéo: vẽ lại đúng vùng đang thấy trong khung 9:16 rồi mới tải lên
            io.execute(() -> {
                File out = null;
                try {
                    Bitmap src = ImageOrientationHelper.decodeSampledAndOrientedBitmap(this, targetUri, 2048);
                    if (src == null) throw new IllegalStateException("decode");
                    Bitmap rendered = StoryCanvasView.render(src, state, canvasWidthAtEdit, OUT_W, OUT_H);
                    out = File.createTempFile("story_edit_", ".jpg", getCacheDir());
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        rendered.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                    }
                    final File f = out;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) { f.delete(); return; }
                        uploadFile(f, "image/jpeg", "story.jpg", index, total, authHeader, caption);
                    });
                } catch (Exception | OutOfMemoryError e) {
                    if (out != null) out.delete();
                    runOnUiThread(() -> {
                        setSubmitting(false, "Chia sẻ lên Story của bạn");
                        Toast.makeText(this, "Không thể xử lý ảnh đã chỉnh", Toast.LENGTH_SHORT).show();
                    });
                }
            });
            return;
        }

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
                        uploadFile(prepared.file, prepared.mimeType, fileName, index, total, authHeader, caption);
                    }

                    @Override
                    public void onError(Exception error) {
                        setSubmitting(false, "Chia sẻ lên Story của bạn");
                        Toast.makeText(CreateStoryActivity.this, "Không thể xử lý ảnh đã chọn", Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    private void uploadFile(File file, String mime, String fileName, int index, int total, String authHeader, String caption) {
        RequestBody requestFile = RequestBody.create(MediaType.parse(mime), file);
        MultipartBody.Part filePart = MultipartBody.Part.createFormData("file", fileName, requestFile);

        ApiClient.getApiService().uploadSingleImage(authHeader, filePart).enqueue(new Callback<UploadResponse>() {
            @Override
            public void onResponse(@NonNull Call<UploadResponse> call, @NonNull Response<UploadResponse> response) {
                ImageOrientationHelper.deleteQuietly(file);
                if (response.isSuccessful() && response.body() != null && response.body().data != null) {
                    String uploadedUrl = !android.text.TextUtils.isEmpty(response.body().data.url)
                            ? response.body().data.url
                            : response.body().data.fullUrl;
                    if (!android.text.TextUtils.isEmpty(uploadedUrl)) {
                        uploadedUrls.add(uploadedUrl);
                        if (index + 1 < total) {
                            uploadAt(index + 1, authHeader, caption);
                        } else {
                            // Đăng từ ảnh cuối về ảnh đầu để ảnh đầu hiện đầu tiên trong trình xem story.
                            createStoryRecord(authHeader, total - 1, caption, 0);
                        }
                        return;
                    }
                }
                setSubmitting(false, "Chia sẻ lên Story của bạn");
                Toast.makeText(CreateStoryActivity.this, "Tải ảnh " + (index + 1) + " thất bại (mã " + response.code() + ")", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onFailure(@NonNull Call<UploadResponse> call, @NonNull Throwable t) {
                ImageOrientationHelper.deleteQuietly(file);
                setSubmitting(false, "Chia sẻ lên Story của bạn");
                Toast.makeText(CreateStoryActivity.this, "Lỗi tải ảnh: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void createStoryRecord(String authHeader, int urlIndex, String caption, int postedCount) {
        final int total = uploadedUrls.size();
        setSubmitting(true, "Đang đăng story " + (postedCount + 1) + "/" + total + "...");
        ApiClient.getApiService().createStory(authHeader, new CreateStoryRequest(uploadedUrls.get(urlIndex), caption))
                .enqueue(new Callback<CreateStoryResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<CreateStoryResponse> call, @NonNull Response<CreateStoryResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            if (urlIndex > 0) {
                                createStoryRecord(authHeader, urlIndex - 1, caption, postedCount + 1);
                                return;
                            }
                            setSubmitting(false, "Chia sẻ lên Story của bạn");
                            Toast.makeText(CreateStoryActivity.this, "Đăng story thành công", Toast.LENGTH_SHORT).show();
                            setResult(RESULT_OK);
                            finish();
                        } else {
                            finishWithPartial(postedCount, total, "mã " + response.code());
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<CreateStoryResponse> call, @NonNull Throwable t) {
                        finishWithPartial(postedCount, total, t.getMessage());
                    }
                });
    }

    private void finishWithPartial(int posted, int total, String reason) {
        setSubmitting(false, "Chia sẻ lên Story của bạn");
        if (posted > 0) {
            Toast.makeText(this, "Mới đăng được " + posted + "/" + total + " ảnh (" + reason + ")", Toast.LENGTH_LONG).show();
            setResult(RESULT_OK);
            finish();
        } else {
            Toast.makeText(this, "Đăng story thất bại (" + reason + ")", Toast.LENGTH_SHORT).show();
        }
    }

    private void setSubmitting(boolean submitting, String label) {
        isSubmitting = submitting;
        btnShareStory.setEnabled(!submitting);
        tvShareStoryLabel.setText(label);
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
}
