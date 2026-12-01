package com.example.dishcision;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.example.dishcision.network.ImageLoader;
import com.example.dishcision.network.ReviewsResponse;

import java.util.Locale;

/** Dựng thẻ đánh giá dùng chung cho trang quán và hồ sơ quán. */
public final class ReviewCardHelper {
    private ReviewCardHelper() {}

    private static final int COLLAPSED_LINES = 3;

    private static int dp(Context ctx, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    public static View build(Context ctx, ReviewsResponse.ReviewItem rev) {
        LinearLayout card = new LinearLayout(ctx);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(ctx, 8);
        card.setLayoutParams(params);
        card.setBackgroundResource(R.drawable.bg_info_box);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(ctx, 12);
        card.setPadding(pad, pad, pad, pad);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        String authorName = "Người dùng";
        String avatarUrl = null;
        if (rev.author != null) {
            if (rev.author.fullName != null && !rev.author.fullName.isEmpty()) authorName = rev.author.fullName;
            else if (rev.author.username != null) authorName = rev.author.username;
            avatarUrl = rev.author.avatarUrl;
        }

        if (avatarUrl != null && !avatarUrl.isEmpty()) {
            ImageView imgAvatar = new ImageView(ctx);
            imgAvatar.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32)));
            imgAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ImageLoader.loadAvatar(imgAvatar, avatarUrl);
            header.addView(imgAvatar);
        } else {
            TextView tvInitial = new TextView(ctx);
            tvInitial.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32)));
            tvInitial.setBackgroundResource(R.drawable.bg_logo_circle);
            tvInitial.setGravity(Gravity.CENTER);
            tvInitial.setText(authorName.substring(0, 1).toUpperCase(Locale.ROOT));
            tvInitial.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
            tvInitial.setTextSize(13f);
            tvInitial.setTypeface(null, Typeface.BOLD);
            header.addView(tvInitial);
        }

        LinearLayout metaCol = new LinearLayout(ctx);
        LinearLayout.LayoutParams mcParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mcParams.setMarginStart(dp(ctx, 10));
        metaCol.setLayoutParams(mcParams);
        metaCol.setOrientation(LinearLayout.VERTICAL);

        TextView tvAuthor = new TextView(ctx);
        tvAuthor.setText(authorName);
        tvAuthor.setTextColor(ContextCompat.getColor(ctx, R.color.text_dark));
        tvAuthor.setTextSize(13f);
        tvAuthor.setTypeface(null, Typeface.BOLD);

        TextView tvMeta = new TextView(ctx);
        String timeStr = MyPostsActivity.formatTime(rev.createdAt);
        // 5 sao ★: sao đã chấm tô vàng, phần còn lại xám
        int stars = Math.max(0, Math.min(5, rev.rating));
        SpannableStringBuilder meta = new SpannableStringBuilder("★★★★★");
        meta.setSpan(new ForegroundColorSpan(0xFFF5A623), 0, stars, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        meta.setSpan(new ForegroundColorSpan(0xFFD0D5DD), stars, 5, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!timeStr.isEmpty()) meta.append(" • " + timeStr);
        tvMeta.setText(meta);
        tvMeta.setTextColor(ContextCompat.getColor(ctx, R.color.text_gray));
        tvMeta.setTextSize(13f);

        metaCol.addView(tvAuthor);
        metaCol.addView(tvMeta);
        header.addView(metaCol);
        card.addView(header);

        if (rev.content != null && !rev.content.trim().isEmpty()) {
            TextView tvBody = new TextView(ctx);
            LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bParams.topMargin = dp(ctx, 8);
            tvBody.setLayoutParams(bParams);
            tvBody.setText(rev.content.trim());
            tvBody.setTextColor(ContextCompat.getColor(ctx, R.color.text_dark));
            tvBody.setTextSize(13f);
            tvBody.setMaxLines(COLLAPSED_LINES);
            tvBody.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(tvBody);

            TextView tvMore = new TextView(ctx);
            LinearLayout.LayoutParams mParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mParams.topMargin = dp(ctx, 4);
            tvMore.setLayoutParams(mParams);
            tvMore.setText("Xem thêm");
            tvMore.setTextColor(ContextCompat.getColor(ctx, R.color.primary));
            tvMore.setTextSize(12f);
            tvMore.setVisibility(View.GONE);
            card.addView(tvMore);

            // chỉ hiện "Xem thêm" khi nội dung thật sự bị cắt
            tvBody.post(() -> {
                Layout l = tvBody.getLayout();
                if (l != null && l.getEllipsisCount(l.getLineCount() - 1) > 0) tvMore.setVisibility(View.VISIBLE);
            });

            card.setOnClickListener(v -> {
                boolean expand = tvBody.getMaxLines() == COLLAPSED_LINES;
                if (expand && tvMore.getVisibility() != View.VISIBLE) return; // không bị cắt: không có gì để mở
                tvBody.setMaxLines(expand ? Integer.MAX_VALUE : COLLAPSED_LINES);
                tvMore.setText(expand ? "Thu gọn" : "Xem thêm");
                if (expand) tvMore.setVisibility(View.VISIBLE);
                else tvBody.post(() -> {
                    Layout l = tvBody.getLayout();
                    tvMore.setVisibility(l != null && l.getEllipsisCount(l.getLineCount() - 1) > 0 ? View.VISIBLE : View.GONE);
                });
            });
        }

        // ảnh kèm đánh giá: ảnh đầu to, đủ rộng để xem
        if (rev.images != null && !rev.images.isEmpty() && !TextUtils.isEmpty(rev.images.get(0).imageUrl)) {
            ImageView imgPhoto = new ImageView(ctx);
            LinearLayout.LayoutParams pParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 180));
            pParams.topMargin = dp(ctx, 8);
            imgPhoto.setLayoutParams(pParams);
            imgPhoto.setScaleType(ImageView.ScaleType.CENTER_CROP);
            ImageLoader.loadImage(imgPhoto, rev.images.get(0).imageUrl);
            card.addView(imgPhoto);
        }

        return card;
    }
}
