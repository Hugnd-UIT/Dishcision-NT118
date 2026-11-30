package com.example.dishcision;

import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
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

/** Tạo story kiểu Instagram/Messenger: khung 9:16, nhiều ảnh, chữ, nhãn dán, vẽ tay, bố cục ghép, xoay/kẹp/kéo. */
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
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private boolean isSubmitting = false;

    private View layoutTools, layoutDrawBar;
    private LinearLayout layoutBrushColors;
    private TextView btnDrawSize;
    private static final int[] PALETTE = {0xFFFFFFFF, 0xFF000000, 0xFFFF3B30, 0xFFFFCC00, 0xFF34C759, 0xFF0A84FF, 0xFFFF2D92};
    private static final float[] BRUSH_DP = {5f, 10f, 20f};
    private static final String[] STICKERS = {
            "🍜", "🍕", "🍔", "🍟", "🍣", "🍰", "☕", "🍹", "🍓", "🍦",
            "🔥", "❤️", "😍", "😋", "😂", "😎", "🥰", "👍", "🎉", "✨",
            "⭐", "📍", "💯", "🤤", "😭", "🙌", "💖", "🌶️", "🧋", "🥤"
    };
    private int brushColor = PALETTE[0];
    private int brushSizeIdx = 1;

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
        stopPreview();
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
        layoutTools = findViewById(R.id.layoutTools);
        layoutDrawBar = findViewById(R.id.layoutDrawBar);
        layoutBrushColors = findViewById(R.id.layoutBrushColors);
        btnDrawSize = findViewById(R.id.btnDrawSize);
    }

    private void setupImagePicker() {
        imagePickerLauncher = registerForActivityResult(
                new ActivityResultContracts.GetMultipleContents(),
                uris -> {
                    if (uris == null) return;
                    // Giải mã lần lượt; mỗi ảnh xong thì thêm thành 1 lớp trong khung
                    for (Uri u : uris) {
                        io.execute(() -> {
                            Bitmap bmp = ImageOrientationHelper.decodeSampledAndOrientedBitmap(this, u, 1600);
                            runOnUiThread(() -> {
                                if (isFinishing() || isDestroyed()) return;
                                if (bmp == null) {
                                    Toast.makeText(this, "Không đọc được ảnh đã chọn", Toast.LENGTH_SHORT).show();
                                } else if (imgStoryPreview.photoCount() >= MAX_STORY_IMAGES) {
                                    Toast.makeText(this, "Mỗi story tối đa " + MAX_STORY_IMAGES + " ảnh", Toast.LENGTH_SHORT).show();
                                } else {
                                    imgStoryPreview.addPhoto(bmp, u); // chọn lớp mới → listener cập nhật giao diện
                                }
                            });
                        });
                    }
                }
        );
    }

    /** Cập nhật dải ảnh nhỏ, nhãn gợi ý và chữ nút chọn ảnh. */
    private void refreshPhotoUi() {
        int photos = imgStoryPreview.photoCount();
        int selected = imgStoryPreview.selectedIndex();
        layoutEmptyPreview.setVisibility(photos > 0 ? View.GONE : View.VISIBLE);
        btnPickPhoto.setText(photos > 0 ? "Thêm ảnh" : "Chọn ảnh");
        btnPickPhoto.setVisibility(photos >= MAX_STORY_IMAGES ? View.GONE : View.VISIBLE);
        tvPhotoCounter.setVisibility(imgStoryPreview.layerCount() > 1 ? View.VISIBLE : View.GONE);
        tvPhotoCounter.setText("Kéo · kẹp để phóng, xoay");
        scrollThumbs.setVisibility(photos > 1 ? View.VISIBLE : View.GONE);
        layoutThumbs.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int size = (int) (56 * d);
        for (int i = 0; i < imgStoryPreview.layerCount(); i++) {
            if (!imgStoryPreview.isPhotoLayer(i)) continue;
            final int idx = i;
            final boolean isSel = i == selected;
            FrameLayout cell = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd((int) (8 * d));
            cell.setLayoutParams(lp);
            GradientDrawable ring = new GradientDrawable();
            ring.setCornerRadius(10 * d);
            ring.setStroke((int) (2 * d), isSel ? 0xFFFF5A36 : 0x33FFFFFF);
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
            ImageOrientationHelper.loadLocalUri(this, iv, imgStoryPreview.layerUri(i), 200);

            cell.setOnClickListener(v -> {
                if (!isSubmitting) imgStoryPreview.select(idx);
            });

            if (isSel) {
                TextView x = new TextView(this);
                x.setText("✕");
                x.setTextColor(0xFFFFFFFF);
                x.setTextSize(10);
                x.setGravity(Gravity.CENTER);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.OVAL);
                bg.setColor(0xCC000000);
                x.setBackground(bg);
                x.setOnClickListener(v -> {
                    if (!isSubmitting) imgStoryPreview.removeLayer(idx);
                });
                cell.addView(x, new FrameLayout.LayoutParams((int) (20 * d), (int) (20 * d), Gravity.TOP | Gravity.END));
            }
            layoutThumbs.addView(cell);
        }
    }

    private void setupListeners() {
        btnBack.setOnClickListener(v -> finish());
        imgStoryPreview.setOnSelectListener(i -> refreshPhotoUi());
        imgStoryPreview.setOnTextTapListener(this::showTextDialog);

        View.OnClickListener pickPhotoClick = v -> {
            if (!isSubmitting) {
                imagePickerLauncher.launch("image/*");
            }
        };
        btnPickPhoto.setOnClickListener(pickPhotoClick);
        layoutEmptyPreview.setOnClickListener(pickPhotoClick);
        btnShareStory.setOnClickListener(v -> publishStory());
        btnSelectMusic.setOnClickListener(v -> showMusicPicker());

        findViewById(R.id.btnToolText).setOnClickListener(v -> { if (needPhoto()) showTextDialog(-1); });
        findViewById(R.id.btnToolSticker).setOnClickListener(v -> { if (needPhoto()) showStickerDialog(); });
        findViewById(R.id.btnToolDraw).setOnClickListener(v -> { if (needPhoto()) setDrawMode(true); });
        findViewById(R.id.btnToolLayout).setOnClickListener(v -> showLayoutDialog());
        setupDrawBar();
    }

    private boolean needPhoto() {
        if (isSubmitting) return false;
        if (imgStoryPreview.photoCount() == 0) {
            Toast.makeText(this, "Hãy chọn ảnh trước", Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    // ---------- chữ ----------

    private void showTextDialog(int editIndex) {
        final boolean editing = editIndex >= 0 && imgStoryPreview.isTextLayer(editIndex);
        final float d = getResources().getDisplayMetrics().density;
        final int[] color = {editing ? imgStoryPreview.layerTextColor(editIndex) : PALETTE[0]};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (20 * d);
        box.setPadding(p, (int) (8 * d), p, 0);

        final EditText et = new EditText(this);
        et.setHint("Nhập chữ...");
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setMaxLines(4);
        if (editing) et.setText(imgStoryPreview.layerText(editIndex));
        box.addView(et);

        final CheckBox cbBg = new CheckBox(this);
        cbBg.setText("Nền chữ");
        cbBg.setChecked(editing && imgStoryPreview.layerTextBg(editIndex));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        final LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) (10 * d), 0, (int) (4 * d));
        hs.addView(row);
        final Runnable refreshDots = () -> {
            for (int i = 0; i < row.getChildCount(); i++) {
                GradientDrawable g = (GradientDrawable) row.getChildAt(i).getBackground();
                boolean on = color[0] == PALETTE[i];
                g.setStroke((int) ((on ? 3 : 1) * d), on ? 0xFFFF5A36 : 0x66000000);
            }
        };
        for (int c : PALETTE) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (32 * d), (int) (32 * d));
            lp.setMarginEnd((int) (10 * d));
            dot.setLayoutParams(lp);
            dot.setOnClickListener(v -> {
                color[0] = c;
                refreshDots.run();
            });
            row.addView(dot);
        }
        refreshDots.run();
        box.addView(hs);
        box.addView(cbBg);

        androidx.appcompat.app.AlertDialog.Builder b = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(editing ? "Sửa chữ" : "Thêm chữ")
                .setView(box)
                .setPositiveButton("Xong", (dlg, w) -> {
                    String t = et.getText().toString().trim();
                    if (t.isEmpty()) return;
                    if (editing) imgStoryPreview.updateText(editIndex, t, color[0], cbBg.isChecked());
                    else imgStoryPreview.addText(t, color[0], cbBg.isChecked());
                })
                .setNegativeButton("Hủy", null);
        if (editing) b.setNeutralButton("Xóa", (dlg, w) -> imgStoryPreview.removeLayer(editIndex));
        androidx.appcompat.app.AlertDialog dialog = b.create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        dialog.show();
        et.requestFocus();
    }

    // ---------- nhãn dán ----------

    private void showStickerDialog() {
        float d = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(this);
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(5);
        int pad = (int) (8 * d);
        grid.setPadding(pad, pad, pad, pad);
        sv.addView(grid);
        final androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Chọn nhãn dán")
                .setView(sv)
                .setNegativeButton("Đóng", null)
                .create();
        for (String s : STICKERS) {
            TextView tv = new TextView(this);
            tv.setText(s);
            tv.setTextSize(30);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(pad, pad, pad, pad);
            tv.setOnClickListener(v -> {
                imgStoryPreview.addSticker(s);
                dialog.dismiss();
            });
            grid.addView(tv);
        }
        dialog.show();
    }

    // ---------- bố cục ghép ảnh ----------

    private void showLayoutDialog() {
        if (isSubmitting) return;
        final int n = imgStoryPreview.photoCount();
        if (n < 2) {
            Toast.makeText(this, "Cần ít nhất 2 ảnh để chọn bố cục", Toast.LENGTH_SHORT).show();
            return;
        }
        final float d = getResources().getDisplayMetrics().density;
        final com.google.android.material.bottomsheet.BottomSheetDialog sheet =
                new com.google.android.material.bottomsheet.BottomSheetDialog(this);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (20 * d), (int) (18 * d), (int) (20 * d), (int) (28 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C1C1E);
        bg.setCornerRadii(new float[]{20 * d, 20 * d, 20 * d, 20 * d, 0, 0, 0, 0});
        box.setBackground(bg);

        TextView title = new TextView(this);
        title.setText("Bố cục ghép ảnh");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(17);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        box.addView(title);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) (16 * d), 0, 0);
        hs.addView(row);
        box.addView(hs);

        String[] names = StoryCanvasView.layoutNames(n);
        for (int i = 0; i <= names.length; i++) {
            final boolean free = i == names.length;
            final int opt = i;
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams((int) (84 * d), ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.setMarginEnd((int) (12 * d));
            tile.setLayoutParams(tlp);
            tile.addView(new LayoutPreview(this, free ? null : StoryCanvasView.layoutCells(n, opt)),
                    new LinearLayout.LayoutParams((int) (54 * d), (int) (96 * d)));
            TextView label = new TextView(this);
            label.setText(free ? "Tự do" : names[i]);
            label.setTextColor(0xFFE0E0E0);
            label.setTextSize(12);
            label.setGravity(Gravity.CENTER);
            label.setPadding(0, (int) (8 * d), 0, 0);
            tile.addView(label);
            tile.setOnClickListener(v -> {
                imgStoryPreview.applyLayout(free ? null : StoryCanvasView.layoutCells(n, opt));
                sheet.dismiss();
            });
            row.addView(tile);
        }
        sheet.setContentView(box);
        sheet.show();
    }

    /** Hình thu nhỏ của một bố cục: các ô bo góc trong khung 9:16; cells == null là "Tự do" (khung nét đứt). */
    private static class LayoutPreview extends View {
        private final float[][] cells;
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint line = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        LayoutPreview(android.content.Context c, float[][] cells) {
            super(c);
            this.cells = cells;
            float d = c.getResources().getDisplayMetrics().density;
            fill.setColor(0xFF48484A);
            line.setStyle(android.graphics.Paint.Style.STROKE);
            line.setStrokeWidth(1.5f * d);
            line.setColor(0xFF8E8E93);
            if (cells == null) line.setPathEffect(new android.graphics.DashPathEffect(new float[]{6 * d, 4 * d}, 0));
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            float d = getResources().getDisplayMetrics().density;
            float w = getWidth(), h = getHeight(), gap = 2 * d, r = 6 * d;
            if (cells == null) {
                canvas.drawRoundRect(new android.graphics.RectF(gap, gap, w - gap, h - gap), r, r, line);
                return;
            }
            for (float[] c : cells) {
                android.graphics.RectF rc = new android.graphics.RectF(c[0] * w + gap, c[1] * h + gap, c[2] * w - gap, c[3] * h - gap);
                canvas.drawRoundRect(rc, r, r, fill);
            }
        }
    }

    // ---------- vẽ tay ----------

    private void setupDrawBar() {
        float d = getResources().getDisplayMetrics().density;
        for (int c : PALETTE) {
            View dot = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            dot.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams((int) (26 * d), (int) (26 * d));
            lp.setMarginEnd((int) (8 * d));
            dot.setLayoutParams(lp);
            dot.setOnClickListener(v -> {
                brushColor = c;
                applyBrush();
            });
            layoutBrushColors.addView(dot);
        }
        btnDrawSize.setOnClickListener(v -> {
            brushSizeIdx = (brushSizeIdx + 1) % BRUSH_DP.length;
            applyBrush();
        });
        findViewById(R.id.btnDrawUndo).setOnClickListener(v -> imgStoryPreview.undoStroke());
        findViewById(R.id.btnDrawDone).setOnClickListener(v -> setDrawMode(false));
        applyBrush();
    }

    private void applyBrush() {
        float d = getResources().getDisplayMetrics().density;
        imgStoryPreview.setBrush(brushColor, BRUSH_DP[brushSizeIdx]);
        btnDrawSize.setTextSize(10 + brushSizeIdx * 7);
        for (int i = 0; i < layoutBrushColors.getChildCount(); i++) {
            GradientDrawable g = (GradientDrawable) layoutBrushColors.getChildAt(i).getBackground();
            boolean on = PALETTE[i] == brushColor;
            g.setStroke((int) ((on ? 3 : 1) * d), on ? 0xFFFF5A36 : 0x88FFFFFF);
        }
    }

    /** Vào/ra chế độ vẽ: ẩn các nút khác để vẽ cho thoải mái. */
    private void setDrawMode(boolean on) {
        imgStoryPreview.setDrawMode(on);
        layoutDrawBar.setVisibility(on ? View.VISIBLE : View.GONE);
        int other = on ? View.GONE : View.VISIBLE;
        layoutTools.setVisibility(other);
        edtStoryCaption.setVisibility(other);
        btnBack.setVisibility(other);
        btnPickPhoto.setVisibility(on ? View.GONE : (imgStoryPreview.photoCount() >= MAX_STORY_IMAGES ? View.GONE : View.VISIBLE));
        tvPhotoCounter.setVisibility(on ? View.GONE : (imgStoryPreview.layerCount() > 1 ? View.VISIBLE : View.GONE));
    }

    @Override
    public void onBackPressed() {
        if (layoutDrawBar.getVisibility() == View.VISIBLE) {
            setDrawMode(false);
            return;
        }
        super.onBackPressed();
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

    // Nhạc là chữ "🎵 Tên - Nghệ sĩ" nối vào chú thích; StoryActivity đọc tên bài này để phát file nhạc tương ứng.
    private void showMusicPicker() {
        if (isSubmitting) return;
        final List<String> items = new ArrayList<>();
        items.add("🚫 Không dùng nhạc");
        for (String s : SONGS) items.add(s);
        items.add("✏️ Nhập tên bài hát khác...");
        int checked = items.indexOf(selectedMusic);
        final int[] pick = {checked >= 0 ? checked : (selectedMusic.isEmpty() ? 0 : -1)};
        // Chạm 1 bài = nghe thử ngay; bấm "Chọn" để dùng bài đang chọn.
        androidx.appcompat.app.AlertDialog dlg = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Chọn nhạc cho story")
                .setSingleChoiceItems(items.toArray(new String[0]), pick[0], (d, which) -> {
                    pick[0] = which;
                    String file = which > 0 && which < items.size() - 1 ? StoryActivity.musicFileFor(items.get(which)) : "";
                    if (file.isEmpty()) stopPreview(); else playPreview(file);
                })
                .setPositiveButton("Chọn", (d, w) -> {
                    int which = pick[0];
                    if (which < 0) return;
                    if (which == 0) setMusic("");
                    else if (which == items.size() - 1) askCustomMusic();
                    else setMusic(items.get(which));
                })
                .setNegativeButton("Hủy", null)
                .create();
        dlg.setOnDismissListener(d -> stopPreview());
        dlg.show();
    }

    private android.media.MediaPlayer previewPlayer;

    private void playPreview(String file) {
        stopPreview();
        try {
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            mp.setAudioAttributes(new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(StoryActivity.musicUrl(file));
            mp.setLooping(true);
            mp.setOnPreparedListener(p -> { if (previewPlayer == p) p.start(); });
            mp.setOnErrorListener((p, w, e) -> true);
            previewPlayer = mp;
            mp.prepareAsync();
        } catch (Exception ignored) { }
    }

    private void stopPreview() {
        if (previewPlayer != null) {
            try { previewPlayer.release(); } catch (Exception ignored) { }
            previewPlayer = null;
        }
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

        if (imgStoryPreview.photoCount() == 0) {
            Toast.makeText(this, "Vui lòng chọn ảnh cho story", Toast.LENGTH_SHORT).show();
            return;
        }

        String caption = edtStoryCaption.getText().toString().trim();
        if (!selectedMusic.isEmpty()) caption = caption.isEmpty() ? selectedMusic : caption + "\n" + selectedMusic;
        uploadStory(authHeader, caption);
    }

    /** Nhiều ảnh (hoặc ảnh đã chỉnh) được ghép đúng như trong khung 9:16 thành 1 ảnh; 1 ảnh chưa chỉnh gửi nguyên bản. */
    private void uploadStory(String authHeader, String caption) {
        setSubmitting(true, "Đang tải ảnh...");

        if (imgStoryPreview.isEdited()) {
            final List<StoryCanvasView.LayerInfo> infos = imgStoryPreview.snapshot();
            final int viewW = imgStoryPreview.getWidth();
            final Bitmap strokeLayer = imgStoryPreview.renderStrokes(OUT_W, OUT_H);
            io.execute(() -> {
                File out = null;
                try {
                    Bitmap rendered = Bitmap.createBitmap(OUT_W, OUT_H, Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(rendered);
                    c.drawColor(0xFF000000);
                    for (StoryCanvasView.LayerInfo li : infos) {
                        Bitmap src = li.bmp;
                        boolean decoded = false;
                        if (li.uri != null) {
                            src = ImageOrientationHelper.decodeSampledAndOrientedBitmap(this, li.uri, 2048);
                            if (src == null) throw new IllegalStateException("decode");
                            decoded = true;
                        }
                        StoryCanvasView.drawLayer(c, src, li.state, li.clip, viewW, OUT_W, OUT_H);
                        if (decoded) src.recycle();
                    }
                    if (strokeLayer != null) c.drawBitmap(strokeLayer, 0, 0, null);
                    out = File.createTempFile("story_edit_", ".jpg", getCacheDir());
                    try (FileOutputStream fos = new FileOutputStream(out)) {
                        rendered.compress(Bitmap.CompressFormat.JPEG, 90, fos);
                    }
                    rendered.recycle();
                    final File f = out;
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) { f.delete(); return; }
                        uploadFile(f, "image/jpeg", "story.jpg", authHeader, caption);
                    });
                } catch (Exception | OutOfMemoryError e) {
                    if (out != null) out.delete();
                    runOnUiThread(() -> {
                        setSubmitting(false, "Chia sẻ lên Story của bạn");
                        Toast.makeText(this, "Không thể xử lý ảnh", Toast.LENGTH_SHORT).show();
                    });
                }
            });
            return;
        }

        final Uri targetUri = imgStoryPreview.firstPhotoUri();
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
                        uploadFile(prepared.file, prepared.mimeType, fileName, authHeader, caption);
                    }

                    @Override
                    public void onError(Exception error) {
                        setSubmitting(false, "Chia sẻ lên Story của bạn");
                        Toast.makeText(CreateStoryActivity.this, "Không thể xử lý ảnh đã chọn", Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    private void uploadFile(File file, String mime, String fileName, String authHeader, String caption) {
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
                        createStoryRecord(authHeader, uploadedUrl, caption);
                        return;
                    }
                }
                setSubmitting(false, "Chia sẻ lên Story của bạn");
                Toast.makeText(CreateStoryActivity.this, "Tải ảnh thất bại (mã " + response.code() + ")", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onFailure(@NonNull Call<UploadResponse> call, @NonNull Throwable t) {
                ImageOrientationHelper.deleteQuietly(file);
                setSubmitting(false, "Chia sẻ lên Story của bạn");
                Toast.makeText(CreateStoryActivity.this, "Lỗi tải ảnh: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void createStoryRecord(String authHeader, String url, String caption) {
        setSubmitting(true, "Đang đăng story...");
        ApiClient.getApiService().createStory(authHeader, new CreateStoryRequest(url, caption))
                .enqueue(new Callback<CreateStoryResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<CreateStoryResponse> call, @NonNull Response<CreateStoryResponse> response) {
                        setSubmitting(false, "Chia sẻ lên Story của bạn");
                        if (response.isSuccessful() && response.body() != null) {
                            Toast.makeText(CreateStoryActivity.this, "Đăng story thành công", Toast.LENGTH_SHORT).show();
                            setResult(RESULT_OK);
                            finish();
                        } else {
                            Toast.makeText(CreateStoryActivity.this, "Đăng story thất bại (mã " + response.code() + ")", Toast.LENGTH_SHORT).show();
                        }
                    }

                    @Override
                    public void onFailure(@NonNull Call<CreateStoryResponse> call, @NonNull Throwable t) {
                        setSubmitting(false, "Chia sẻ lên Story của bạn");
                        Toast.makeText(CreateStoryActivity.this, "Đăng story thất bại (" + t.getMessage() + ")", Toast.LENGTH_SHORT).show();
                    }
                });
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
