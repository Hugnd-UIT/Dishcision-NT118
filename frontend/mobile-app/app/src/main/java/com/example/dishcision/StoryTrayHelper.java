package com.example.dishcision;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.example.dishcision.network.FollowingRestaurantsResponse;
import com.example.dishcision.network.ImageLoader;
import com.example.dishcision.network.TokenManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Hàng story nằm ngang (kiểu Facebook/Instagram): ô "Thêm story" đầu tiên rồi story của các tài khoản khác. */
public final class StoryTrayHelper {

    private StoryTrayHelper() {}

    /** @param onCreateStory gọi khi người dùng bấm tạo story (mở màn tạo story). */
    public static void render(Context ctx, LinearLayout container,
                              List<FollowingRestaurantsResponse.StoryItem> stories, Runnable onCreateStory) {
        container.removeAllViews();

        Map<Integer, FollowingRestaurantsResponse.StoryItem> byUser = new LinkedHashMap<>();
        for (FollowingRestaurantsResponse.StoryItem st : stories) {
            if (st.userId > 0 && !byUser.containsKey(st.userId)) byUser.put(st.userId, st);
        }
        int currentUserId = new TokenManager(ctx).getUserId();
        FollowingRestaurantsResponse.StoryItem mine = currentUserId > 0 ? byUser.remove(currentUserId) : null;

        int pad = dp(ctx, 3);

        // 1. Story của bạn / Thêm story (luôn ở đầu)
        LinearLayout addCol = column(ctx, 0);
        RelativeLayout addRing = ring(ctx, mine != null ? R.drawable.bg_story_ring : R.drawable.bg_add_story_ring, pad);
        ImageView addAvatar = avatar(ctx, R.drawable.ic_profile);
        if (mine != null && mine.avatarUrl != null && !mine.avatarUrl.isEmpty()) ImageLoader.loadAvatar(addAvatar, mine.avatarUrl);
        addRing.addView(addAvatar);

        // Huy hiệu (+) góc dưới phải avatar
        RelativeLayout.LayoutParams badgeLp = new RelativeLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20));
        badgeLp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        badgeLp.addRule(RelativeLayout.ALIGN_PARENT_END);
        FrameLayout badge = new FrameLayout(ctx);
        badge.setLayoutParams(badgeLp);
        badge.setBackgroundResource(R.drawable.bg_add_story_badge);
        ImageView plus = new ImageView(ctx);
        FrameLayout.LayoutParams plusLp = new FrameLayout.LayoutParams(dp(ctx, 12), dp(ctx, 12));
        plusLp.gravity = Gravity.CENTER;
        plus.setLayoutParams(plusLp);
        plus.setImageResource(R.drawable.ic_add);
        plus.setColorFilter(ContextCompat.getColor(ctx, R.color.white));
        badge.addView(plus);
        badge.setOnClickListener(v -> onCreateStory.run());
        addRing.addView(badge);

        TextView addLabel = label(ctx, mine != null ? "Story của bạn" : "Thêm story", true);
        addCol.addView(addRing);
        addCol.addView(addLabel);

        View.OnClickListener open;
        if (mine != null) {
            final FollowingRestaurantsResponse.StoryItem m = mine;
            open = v -> openStory(ctx, m, "Story của bạn");
        } else {
            open = v -> onCreateStory.run();
        }
        addRing.setOnClickListener(open);
        addLabel.setOnClickListener(open);
        container.addView(addCol);

        // 2. Story của các tài khoản khác
        for (FollowingRestaurantsResponse.StoryItem st : byUser.values()) {
            LinearLayout col = column(ctx, dp(ctx, 10));
            RelativeLayout ring = ring(ctx, R.drawable.bg_story_ring, pad);
            ImageView av = avatar(ctx, R.drawable.logo);
            if (st.avatarUrl != null && !st.avatarUrl.isEmpty()) ImageLoader.loadAvatar(av, st.avatarUrl);
            ring.addView(av);
            col.addView(ring);
            col.addView(label(ctx, st.storeName != null ? st.storeName : "", false));
            col.setOnClickListener(v -> openStory(ctx, st, st.storeName));
            container.addView(col);
        }
    }

    private static void openStory(Context ctx, FollowingRestaurantsResponse.StoryItem st, String fallbackName) {
        Intent intent = new Intent(ctx, StoryActivity.class);
        intent.putExtra(StoryActivity.EXTRA_USER_ID, st.userId);
        intent.putExtra(StoryActivity.EXTRA_STORE_NAME, st.storeName != null ? st.storeName : fallbackName);
        ctx.startActivity(intent);
    }

    private static LinearLayout column(Context ctx, int marginStart) {
        LinearLayout col = new LinearLayout(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(ctx, 72), LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(marginStart);
        col.setLayoutParams(lp);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClickable(true);
        col.setFocusable(true);
        return col;
    }

    private static RelativeLayout ring(Context ctx, int bg, int pad) {
        RelativeLayout ring = new RelativeLayout(ctx);
        ring.setLayoutParams(new LinearLayout.LayoutParams(dp(ctx, 60), dp(ctx, 60)));
        ring.setBackgroundResource(bg);
        ring.setPadding(pad, pad, pad, pad);
        return ring;
    }

    private static ImageView avatar(Context ctx, int placeholder) {
        ImageView iv = new ImageView(ctx);
        iv.setLayoutParams(new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageResource(placeholder);
        return iv;
    }

    private static TextView label(Context ctx, String text, boolean bold) {
        TextView tv = new TextView(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 6);
        tv.setLayoutParams(lp);
        tv.setMaxLines(1);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setText(text);
        tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_dark));
        tv.setTextSize(12f);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        return tv;
    }

    private static int dp(Context ctx, int dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }
}
